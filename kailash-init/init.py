#!/usr/bin/env python3
#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

import base64
import hashlib
import http.cookiejar
import importlib
import json
import logging
import os
import re
import subprocess
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
from collections.abc import Mapping, Sequence
from pathlib import Path
from typing import Any, NamedTuple, NoReturn

LOG: logging.Logger = logging.getLogger("kailash-init")

_REGISTER_RETRY_DEADLINE_SECONDS: float = 120.0
_REGISTER_RETRY_INTERVAL_SECONDS: float = 5.0

_READY_DEADLINE_SECONDS: float = 180.0
_READY_POLL_INTERVAL_SECONDS: float = 3.0

_OPENER: urllib.request.OpenerDirector = urllib.request.build_opener(
    urllib.request.ProxyHandler({})
)

class InstanceSpec:

    __slots__ = (
        "category", "name", "capacity", "endpoint", "version",
        "management_url", "admin_username", "admin_password", "attributes",
    )

    def __init__(
        self, category: str, name: str, capacity: int, endpoint: str,
        version: str | None = None, management_url: str | None = None,
        admin_username: str | None = None, admin_password: str | None = None,
        attributes: dict[str, str] | None = None,
    ) -> None:
        self.category = category
        self.name = name
        self.capacity = capacity
        self.endpoint = endpoint
        self.version = version
        self.management_url = management_url
        self.admin_username = admin_username
        self.admin_password = admin_password
        self.attributes = attributes if attributes is not None else {}

    def __repr__(self) -> str:
        return f"InstanceSpec({self.category}/{self.name})"

def _fail(message: str) -> NoReturn:
    LOG.error("%s", message)
    sys.exit(1)

OPS_SCRIPT_DIR: Path = Path("/ops-accounts")

_INSTANCE_NAME_RE: re.Pattern[str] = re.compile(r"^[a-z0-9][a-z0-9-]*$")

_PG_DB_RE: re.Pattern[str] = re.compile(r"^[A-Za-z0-9_]+$")

class OpsTask(NamedTuple):

    label: str
    host: str
    argv: tuple[str, ...] | None
    sql_file: str | None
    extra_env: dict[str, str]

def split_sql_statements(text: str) -> list[str]:

    lines = [ln for ln in text.splitlines() if ln.strip() and not ln.strip().startswith("--")]
    parts = [part.strip() for part in "\n".join(lines).split(";")]
    return [part for part in parts if part]

def _require_ops_env(env: Mapping[str, str], key: str, instance: str) -> str:

    value = env.get(key, "").strip()
    if not value:
        _fail(f"实例 {instance} 声明了 ops 注册但缺 env {key}（compose kailash-init 段注入清单核对）")
    return value

def _ops_plan_postgresql(env: Mapping[str, str], spec: "InstanceSpec") -> OpsTask:
    user = _require_ops_env(env, "OPS_PG_SUPERUSER_USER", spec.name)
    password = _require_ops_env(env, "OPS_PG_SUPERUSER_PASSWORD", spec.name)
    ops_password = _require_ops_env(env, "PG_OPS_PASSWORD", spec.name)

    db = spec.endpoint.rsplit("/", 1)[-1].strip()
    if not _PG_DB_RE.fullmatch(db):
        _fail(f"实例 {spec.name} 的 PG endpoint 无法解析合法库名：{spec.endpoint}")
    argv = (
        "sh", "-c",
        f'psql -h {spec.name} -p 5432 -U "$PG_SUPER_USER" -d "{db}" '
        f"-v ON_ERROR_STOP=1 -f {OPS_SCRIPT_DIR}/pg.sql",
    )
    return OpsTask(
        f"postgresql/{spec.name}", spec.name, argv, None,
        {"PGPASSWORD": password, "PG_SUPER_USER": user, "PG_OPS_PASSWORD": ops_password},
    )

def _ops_plan_mysql(env: Mapping[str, str], spec: "InstanceSpec") -> OpsTask:
    super_pw = _require_ops_env(env, "OPS_MYSQL_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "MYSQL_OPS_PASSWORD", spec.name)
    if not re.fullmatch(r"[A-Za-z0-9]+", ops_pw):
        _fail(f"实例 {spec.name} 的 MYSQL_OPS_PASSWORD 含非字母数字字符——占位符拼接约定只允许生成器字形")
    return OpsTask(
        f"mysql/{spec.name}", spec.name, None, str(OPS_SCRIPT_DIR / "mysql.sql"),
        {"MYSQL_SUPERUSER_PASSWORD": super_pw, "MYSQL_OPS_PASSWORD": ops_pw},
    )

def _ops_plan_redis(env: Mapping[str, str], spec: "InstanceSpec") -> OpsTask:
    super_pw = _require_ops_env(env, "OPS_REDIS_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "REDIS_OPS_PASSWORD", spec.name)

    argv = (
        "sh", "-c",
        f'sed "s/__REDIS_OPS_PASSWORD__/$REDIS_OPS_PASSWORD/" {OPS_SCRIPT_DIR}/redis.txt '
        f"| grep -vE '^[[:space:]]*(#|$)' "
        f'| redis-cli --no-auth-warning -h {spec.name} -p 6379',
    )
    return OpsTask(
        f"redis/{spec.name}", spec.name, argv, None,
        {"REDISCLI_AUTH": super_pw, "REDIS_OPS_PASSWORD": ops_pw},
    )

def _ops_plan_elasticsearch(env: Mapping[str, str], spec: "InstanceSpec") -> OpsTask:
    super_pw = _require_ops_env(env, "OPS_ES_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "ES_OPS_PASSWORD", spec.name)
    argv = ("bash", str(OPS_SCRIPT_DIR / "es.sh"))
    return OpsTask(
        f"elasticsearch/{spec.name}", spec.name, argv, None,
        {"ES_URL": f"http://{spec.name}:9200", "ELASTIC_PASSWORD": super_pw, "ES_OPS_PASSWORD": ops_pw},
    )

def _ops_plan_minio(env: Mapping[str, str], spec: "InstanceSpec") -> OpsTask:
    user = _require_ops_env(env, "OPS_MINIO_SUPERUSER_USER", spec.name)
    password = _require_ops_env(env, "OPS_MINIO_SUPERUSER_PASSWORD", spec.name)
    ops_pw = _require_ops_env(env, "MINIO_OPS_PASSWORD", spec.name)

    argv = ("bash", str(OPS_SCRIPT_DIR / "minio.sh"))
    return OpsTask(
        f"minio/{spec.name}", spec.name, argv, None,
        {
            "MINIO_URL": f"http://{spec.name}:9000",
            "MINIO_ROOT_USER": user,
            "MINIO_ROOT_PASSWORD": password,
            "MINIO_OPS_PASSWORD": ops_pw,
            "HOME": "/tmp",
        },
    )

_OPS_BUILDERS = {
    "postgresql": _ops_plan_postgresql,
    "elasticsearch": _ops_plan_elasticsearch,
    "redis": _ops_plan_redis,
    "minio": _ops_plan_minio,
    "mysql": _ops_plan_mysql,
}

def ops_bootstrap_plan(
    env: Mapping[str, str], specs: Sequence["InstanceSpec"]
) -> list[OpsTask]:

    tasks: list[OpsTask] = []
    for spec in specs:
        if not _INSTANCE_NAME_RE.fullmatch(spec.name):
            _fail(f"实例名非法（栈内寻址/sh 嵌入安全约束）：{spec.name!r}")
        prefix = _prefix_of(spec.name)
        if not env.get(f"{prefix}_OPS_USERNAME", "").strip():
            if spec.category in _OPS_BUILDERS:
                LOG.info(
                    "实例 %s（%s）未声明 %s_OPS_*——按 ADMIN_* 直连形态注册，不建 ops 账号",
                    spec.name, spec.category, prefix,
                )
            continue
        builder = _OPS_BUILDERS.get(spec.category)
        if builder is None:
            _fail(f"实例 {spec.name} 声明了 OPS_* 但类别 {spec.category} 无 ops 建号适配器")
        tasks.append(builder(env, spec))
    return tasks

def _run_ops_bootstrap(env: Mapping[str, str], specs: Sequence["InstanceSpec"]) -> None:

    tasks = ops_bootstrap_plan(env, specs)
    if not tasks:
        LOG.info("ops 建号：无声明 OPS_* 的实例，跳过")
        return
    if not OPS_SCRIPT_DIR.is_dir():
        _fail(f"ops 脚本目录未挂载：{OPS_SCRIPT_DIR}（compose kailash-init 段 volumes 核对）")
    for task in tasks:
        LOG.info("ops 建号: %s", task.label)
        if task.argv is not None:
            result = subprocess.run(task.argv, env={**os.environ, **task.extra_env}, check=False)
            if result.returncode != 0:
                _fail(f"ops 建号失败（{task.label}，exit {result.returncode}）——输出见上方日志")
        else:
            _run_mysql_task(task)
    LOG.info("ops 建号完成：%d 实例", len(tasks))

def _run_mysql_task(task: OpsTask) -> None:

    pymysql: Any = importlib.import_module("pymysql")
    assert task.sql_file is not None
    text = Path(task.sql_file).read_text(encoding="utf-8")
    text = text.replace("__MYSQL_OPS_PASSWORD__", task.extra_env["MYSQL_OPS_PASSWORD"])
    conn: Any = pymysql.connect(
        host=task.host, port=3306, user="root",
        password=task.extra_env["MYSQL_SUPERUSER_PASSWORD"],
    )
    try:
        with conn.cursor() as cur:
            for stmt in split_sql_statements(text):
                cur.execute(stmt)
        conn.commit()
    finally:
        conn.close()

def _prefix_of(service_name: str) -> str:

    return service_name.upper().replace("-", "_")

_IDP_SPA_CLIENT_ID: str = "tangka-user"
_IDP_SPA_REDIRECT_URI: str = "http://127.0.0.1:5173/user/oidc/callback"

_TOKEN_RENEW_MARGIN_SECONDS: float = 10.0

class _NoRedirect(urllib.request.HTTPRedirectHandler):

    def redirect_request(
        self, req: urllib.request.Request, fp: Any, code: int, msg: str, headers: Any, newurl: str
    ) -> None:
        return None

def _location_param(location: str, name: str) -> str | None:

    query_start = location.find("?")
    if query_start < 0:
        return None
    for pair in location[query_start + 1 :].split("&"):
        eq = pair.find("=")
        if eq > 0 and name == pair[:eq]:
            return urllib.parse.unquote(pair[eq + 1 :])
    return None

def _bootstrap_iam_token(
    iam_url: str, issuer_host: str, tenant: str, email: str, password: str
) -> str:

    host_header = issuer_host.split("://", 1)[-1]
    headers = {"Host": host_header}
    cookie_jar = http.cookiejar.CookieJar()
    opener = urllib.request.build_opener(
        urllib.request.ProxyHandler({}),
        urllib.request.HTTPCookieProcessor(cookie_jar),
        _NoRedirect(),
    )

    def open(url: str, **kw: Any) -> tuple[int, str, Any]:
        req = urllib.request.Request(url, headers={**headers, **kw.pop("headers", {})}, **kw)
        try:
            with opener.open(req, timeout=30) as resp:
                return resp.status, resp.read().decode("utf-8", errors="replace"), resp.headers
        except urllib.error.HTTPError as e:
            return e.code, e.read().decode("utf-8", errors="replace"), e.headers

    status, body, _ = open(f"{iam_url}/idp/login")
    if status != 200:
        _fail(f"iam 登录页 HTTP {status}（核对 KAILASH_IAM_URL）：{body[:200]}")
    csrf = next(
        (c.value for c in cookie_jar if c.name == "XSRF-TOKEN"), None
    )
    if not csrf:
        _fail("iam 登录页未发 XSRF-TOKEN cookie——登录链前置缺失")
    status, body, _ = open(
        f"{iam_url}/idp/api/login",
        data=json.dumps(
            {"tenantCode": tenant, "identifier": email, "password": password}
        ).encode("utf-8"),
        headers={"Content-Type": "application/json", "X-XSRF-TOKEN": csrf},
        method="POST",
    )
    if status != 204:
        _fail(f"iam JSON 登录 HTTP {status}（核对 KAILASH_IAM_ROOT_EMAIL/PASSWORD）：{body[:200]}")

    verifier = base64.urlsafe_b64encode(os.urandom(48)).decode().rstrip("=")
    challenge = base64.urlsafe_b64encode(
        hashlib.sha256(verifier.encode()).digest()
    ).decode().rstrip("=")
    authorize_url = (
        f"{iam_url}/oauth2/authorize?response_type=code&client_id={_IDP_SPA_CLIENT_ID}"
        f"&redirect_uri={urllib.parse.quote(_IDP_SPA_REDIRECT_URI, safe='')}"
        f"&scope=openid%20profile&state=kailash-init-{os.urandom(8).hex()}"
        f"&code_challenge={challenge}&code_challenge_method=S256"
    )
    status, body, resp_headers = open(authorize_url)
    if status != 302:
        _fail(f"iam authorize HTTP {status}（预期 302）：{body[:200]}")
    code = _location_param(resp_headers.get("Location", ""), "code")
    if not code:
        _fail("iam authorize 302 Location 无授权码")

    status, body, _ = open(
        f"{iam_url}/oauth2/token",
        data=urllib.parse.urlencode(
            {
                "grant_type": "authorization_code",
                "code": code,
                "redirect_uri": _IDP_SPA_REDIRECT_URI,
                "client_id": _IDP_SPA_CLIENT_ID,
                "code_verifier": verifier,
            }
        ).encode("utf-8"),
        headers={"Content-Type": "application/x-www-form-urlencoded"},
        method="POST",
    )
    if status != 200:
        _fail(f"iam token 交换 HTTP {status}：{body[:200]}")
    access: Any = json.loads(body).get("access_token")
    if not isinstance(access, str) or not access:
        _fail("iam token 响应缺 access_token")
    return access

def _jwt_exp(token: str) -> float:

    payload_b64 = token.split(".")[1]
    payload = json.loads(
        base64.urlsafe_b64decode(payload_b64 + "=" * (-len(payload_b64) % 4)).decode("utf-8")
    )
    exp: Any = payload.get("exp")
    if not isinstance(exp, (int, float)):
        _fail("iam token payload 缺 exp——无法做重引导判断")
    return float(exp)

class _IamTokenSource:

    def __init__(self, iam_url: str, issuer_host: str, tenant: str, email: str, password: str) -> None:
        self._args = (iam_url, issuer_host, tenant, email, password)
        self._token: str = ""
        self._exp: float = 0.0

    def token(self) -> str:
        if self._token and time.time() < self._exp - _TOKEN_RENEW_MARGIN_SECONDS:
            return self._token
        self._token = _bootstrap_iam_token(*self._args)
        self._exp = _jwt_exp(self._token)
        LOG.info("iam root token 已引导（剩余 %.0fs）", max(self._exp - time.time(), 0.0))
        return self._token

def parse_instances(env: Mapping[str, str]) -> tuple[InstanceSpec, ...]:

    raw = env.get("INSTANCES", "").strip()
    if not raw:
        _fail("env INSTANCES 未设置——kailash-init environment 契约缺失")
    specs: list[InstanceSpec] = []
    for service_name in raw.split():
        prefix = _prefix_of(service_name)

        def require(key: str) -> str:
            value = env.get(key, "").strip()
            if not value:
                _fail(f"env {key} 未设置（实例 {service_name} 必填键）")
            return value

        category = require(f"{prefix}_CATEGORY")
        capacity_raw = require(f"{prefix}_CAPACITY")
        endpoint = require(f"{prefix}_ENDPOINT")
        admin_user = env.get(f"{prefix}_ADMIN_USERNAME", "").strip() or None
        admin_password = env.get(f"{prefix}_ADMIN_PASSWORD", "").strip() or None
        ops_user = env.get(f"{prefix}_OPS_USERNAME", "").strip() or None
        ops_password = env.get(f"{prefix}_OPS_PASSWORD", "").strip() or None
        if admin_user is not None and ops_user is not None:
            _fail(
                f"实例 {service_name} 管理凭证撞名：{prefix}_ADMIN_* 与 {prefix}_OPS_* "
                f"两写法并存——同义两键，只留一对（ops 账号用 OPS_*，真 admin 用 ADMIN_*）"
            )
        for tag, user, password in (("ADMIN", admin_user, admin_password), ("OPS", ops_user, ops_password)):
            if (user is None) != (password is None):
                _fail(
                    f"实例 {service_name} 管理凭证半对：{prefix}_{tag}_USERNAME 与 "
                    f"{prefix}_{tag}_PASSWORD 必须成对设置（或都不设）"
                )
        if ops_user is not None:
            admin_user, admin_password = ops_user, ops_password
        attributes = {
            key[len(f"{prefix}_ATTR_"):]: value.strip()
            for key, value in env.items()
            if key.startswith(f"{prefix}_ATTR_")
        }
        specs.append(InstanceSpec(
            category=category, name=service_name, capacity=int(capacity_raw),
            endpoint=endpoint, version=env.get(f"{prefix}_VERSION", "").strip() or None,
            management_url=env.get(f"{prefix}_MANAGEMENT_URL", "").strip() or None,
            admin_username=admin_user, admin_password=admin_password,
            attributes=attributes,
        ))
    return tuple(specs)

def expected_counts(specs: Sequence[InstanceSpec]) -> dict[str, int]:

    counts: dict[str, int] = {}
    for spec in specs:
        counts[spec.category] = counts.get(spec.category, 0) + 1
    return counts

def payload_of(spec: InstanceSpec) -> dict[str, Any]:

    return {
        "version": spec.version,
        "endpoint": spec.endpoint,
        "managementUrl": spec.management_url,
        "adminCredentials": (
            None if spec.admin_username is None or spec.admin_password is None
            else {"username": spec.admin_username, "password": spec.admin_password}
        ),
        "capacity": spec.capacity,
        "attributes": spec.attributes,
    }

def _request(

    method: str, url: str, *, body: Mapping[str, Any] | None = None,
    basic: tuple[str, str] | None = None, bearer: str | None = None,
) -> tuple[int, str]:

    headers = {"Content-Type": "application/json"}
    if basic is not None:
        import base64
        token = base64.b64encode(f"{basic[0]}:{basic[1]}".encode()).decode("ascii")
        headers["Authorization"] = f"Basic {token}"
    if bearer is not None:
        headers["Authorization"] = f"Bearer {bearer}"
    data = None if body is None else json.dumps(body).encode("utf-8")
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with _OPENER.open(req, timeout=30) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", errors="replace")

def _require_env(key: str) -> str:
    value = os.environ.get(key, "").strip()
    if not value:
        _fail(f"env {key} 未设置——kailash-init environment 契约缺失")
    return value

def _create_local_user(
    base_url: str,
    root_password: str,
    user: str,
    password: str,
    role: str,
    agent_pool: str | None = None,
) -> None:

    status, body = _request(
        "POST", f"{base_url}/api/auth/login",
        body={"username": "root", "password": root_password},
    )
    if status != 200:
        _fail(f"root 登录失败 HTTP {status}（核对 KAILASH_ROOT_PASSWORD）：{body[:200]}")
    token: Any = json.loads(body).get("token")
    if not isinstance(token, str) or not token:
        _fail("root 登录响应无 token")
    body_fields: dict[str, Any] = {
        "username": user,
        "nickName": user,
        "password": password,
        "role": role,
    }
    if agent_pool is not None:
        body_fields["agentPool"] = agent_pool
    status, body = _request(
        "POST", f"{base_url}/api/users",
        body=body_fields,
        bearer=token,
    )
    if status == 409:
        LOG.info("%s 账号已存在: %s", role, user)
    elif status < 200 or status >= 300:
        _fail(f"创建 {role} 账号失败 HTTP {status}：{body[:200]}")
    else:
        LOG.info("%s 账号已创建: %s", role, user)

def _register_instances(
    base_url: str,
    root_password: str,
    specs: Sequence[InstanceSpec],
    token_source: "_IamTokenSource | None" = None,
) -> None:

    for spec in specs:
        url = f"{base_url}/api/categories/{spec.category}/instances/{spec.name}"
        deadline = time.monotonic() + _REGISTER_RETRY_DEADLINE_SECONDS
        while True:
            auth: dict[str, Any] = (
                {"bearer": token_source.token()} if token_source is not None else {"basic": ("root", root_password)}
            )
            status, body = _request("PUT", url, body=payload_of(spec), **auth)
            if 200 <= status < 300:
                LOG.info("已注册: %s/%s", spec.category, spec.name)
                break
            if status == 400 and "instance_unreachable" in body and time.monotonic() < deadline:
                LOG.warning("实例未就绪，%.0fs 后重试: %s/%s", _REGISTER_RETRY_INTERVAL_SECONDS, spec.category, spec.name)
                time.sleep(_REGISTER_RETRY_INTERVAL_SECONDS)
                continue
            _fail(f"注册失败 {spec.category}/{spec.name} HTTP {status}：{body[:300]}")

def _wait_ready(
    base_url: str,
    expected: Mapping[str, int],
    basic: tuple[str, str] | None = None,
    token_source: "_IamTokenSource | None" = None,
) -> None:

    deadline = time.monotonic() + _READY_DEADLINE_SECONDS
    while True:
        auth: dict[str, Any] = {}
        if token_source is not None:
            auth["bearer"] = token_source.token()
        else:
            auth["basic"] = basic if basic is not None else ("root", "")
        status, body = _request("GET", f"{base_url}/api/categories", **auth)
        if status == 200:
            items: Any = json.loads(body)
            if isinstance(items, list):
                counts = {
                    str(item.get("category")): int(item.get("instanceCount", 0))
                    for item in items if isinstance(item, dict)
                }
                pending = {
                    cat: want for cat, want in expected.items()
                    if counts.get(cat, 0) < want
                }
                if not pending:
                    LOG.info("全部实例到齐: %s", counts)
                    return
                LOG.info("实例未到齐（当前/预期）: %s", {
                    cat: f"{counts.get(cat, 0)}/{want}" for cat, want in pending.items()
                })
        if time.monotonic() >= deadline:
            _fail(f"就绪校验超时（{_READY_DEADLINE_SECONDS:.0f}s）——最近响应 HTTP {status}: {body[:200]}")
        time.sleep(_READY_POLL_INTERVAL_SECONDS)

def _wait_relay_ready(relay_url: str) -> None:

    deadline = time.monotonic() + _READY_DEADLINE_SECONDS
    status = 0
    body = ""
    while True:
        try:
            status, body = _request("GET", f"{relay_url}/actuator/health")
        except urllib.error.URLError as e:

            status, body = 0, str(e)
        if status == 200:
            try:
                payload: Any = json.loads(body)
            except json.JSONDecodeError:
                payload = None
            if isinstance(payload, dict) and payload.get("status") == "UP":
                LOG.info("独立 cdp-relay 已就绪: %s", relay_url)
                return
        if time.monotonic() >= deadline:
            _fail(
                f"独立 cdp-relay 就绪校验超时（{_READY_DEADLINE_SECONDS:.0f}s）——"
                f"最近响应 HTTP {status}: {body[:200]}（核对 AGENT 账号密码与 relay 日志）"
            )
        time.sleep(_READY_POLL_INTERVAL_SECONDS)

def main() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s [kailash-init] %(message)s")
    base_url = os.environ.get("KAILASH_URL", "http://kailash:18080").strip()
    root_password = _require_env("KAILASH_ROOT_PASSWORD")
    specs = parse_instances(os.environ)
    _run_ops_bootstrap(os.environ, specs)

    token_source: _IamTokenSource | None = None
    ready_basic: tuple[str, str] | None = None
    if os.environ.get("KAILASH_AUTH_MODE", "").strip() == "external":
        token_source = _IamTokenSource(
            _require_env("KAILASH_IAM_URL"),
            _require_env("KAILASH_IAM_ISSUER"),
            _require_env("KAILASH_IAM_TENANT_CODE"),
            _require_env("KAILASH_IAM_ROOT_EMAIL"),
            _require_env("KAILASH_IAM_ROOT_PASSWORD"),
        )
        LOG.info(
            "external 模式：跳过 e2e 用户创建（用户面归 wxcount-iam），注册/就绪校验用 iam root Bearer"
        )
    else:

        e2e_password = os.environ.get("KAILASH_CLIENT_PASSWORD", "").strip()
        if e2e_password:
            e2e_user = os.environ.get("KAILASH_CLIENT_USER", "e2e-runner").strip()
            _create_local_user(base_url, root_password, e2e_user, e2e_password, "USER")
            ready_basic = (e2e_user, e2e_password)
        else:
            LOG.info("KAILASH_CLIENT_PASSWORD 未设置——跳过 e2e 用户创建（用户经运维工具管理），就绪校验用 root")
            ready_basic = ("root", root_password)
        relay_agent_password = _require_env("KAILASH_CDP_RELAY_AGENT_PASSWORD")
        relay_agent_user = os.environ.get(
            "KAILASH_CDP_RELAY_AGENT_USERNAME", "kailash-cdp-relay"
        ).strip()

        _create_local_user(
            base_url,
            root_password,
            relay_agent_user,
            relay_agent_password,
            "AGENT",
            agent_pool="PROVIDER",
        )
    LOG.info("开始初始化：%d 实例（%s）", len(specs), ", ".join(s.name for s in specs))
    _register_instances(base_url, root_password, specs, token_source=token_source)
    _wait_ready(base_url, expected_counts(specs), basic=ready_basic, token_source=token_source)
    _wait_relay_ready(
        os.environ.get("KAILASH_CDP_RELAY_URL", "http://kailash-cdp-relay:18081").strip()
    )
    LOG.info("kailash-init 完成")

if __name__ == "__main__":
    main()
