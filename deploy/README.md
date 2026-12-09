# deploy/ — kailash 三套部署栈

本目录是 kailash 的**部署入口**，与 `e2e/stack/`（自动化测试栈）严格分开：

| 目录 | 用途 | 服务范围 |
| --- | --- | --- |
| `full/` | 完整参考栈（11 类资源） | kailash 控制面 + 公共 agent + relay + tunnel + 11 类基础设施（三种 Redis 各一个实例） |
| `standard/` | 精简参考栈 | PostgreSQL、Elasticsearch、redis-pinned、MinIO、MySQL 8、RabbitMQ、Chrome |
| `embedded/` | 内嵌模式演示栈 | kailash（内嵌 agent）+ PostgreSQL + init；无独立 agent/relay/tunnel |
| `ops/` | 三栈共用运维实现 | 纯 Python 标准库（禁止 import wxinfra，不依赖仓 venv） |

`e2e/stack/` 只用于自动化测试，不是参考栈，也不要拿来部署真实环境。

## 目录与入口

每套栈只持有 compose、env 示例、agent 清单、`stack.json` 和自己的薄入口：

```
deploy/
├── ops/            # 共用实现：config/compose/process/api/registry/backup/cli
├── full/           # docker-compose.yml + .env.example + .env.local.example + stack.json
│   ├── ops.py      # python3 ops.py <command> [args...]
│   ├── up.py / down.py / init.py / check.py / user.py
│   ├── backup.py / restore.py / update-deps.py
│   └── configs/    # agent.yml、redis-init.sh、ops-accounts/*、users.json.example ...
├── standard/
└── embedded/
```

入口按顺序找共用实现：当前栈目录的 `ops/`（手动拷贝到部署仓后的形态），否则父目录的
`ops/`（源码仓形态）。因此源码仓直接运行与把 `deploy/full/*` + `deploy/ops/` 拷到
部署仓根都能工作。

## 通用流程

```bash
cd deploy/<stack>
cp .env.example .env      # 首次；镜像/端口团队默认
python3 init.py           # 生成 .env.local（随机凭证 + 机器地址），预建 data//logs/
docker compose --env-file .env --env-file .env.local pull   # 先拉齐镜像再 preflight
python3 check.py          # preflight：配置/镜像/端口
python3 up.py             # compose up -d + 等 kailash-init 退出码
python3 check.py --smoke-slot   # 健康 + 实例数 + 真实 slot acquire/use/release
python3 down.py           # 停机（数据保留在 ./data）
```

**embedded 例外流程**（init 镜像 `kailash-init-local:dev` 是本地构建、组合镜像由 up.py
现 build，registry 上不存在——先跑上面的 `pull`/`check` 会在镜像齐全性上直接失败）：
仓根构建 kailash-init-local:dev（命令见 `deploy/embedded/README.md`「init 镜像必须本地构建」）
→ `python3 init.py` → `python3 up.py`（内部先 `docker compose build` 组合镜像并拉基础镜像）
→ `python3 check.py --smoke-slot`。

`up.py` 会：校验 Chrome 白名单（full/standard）→ 渲染 `configs/agent.yml` 的
`${KAILASH_PUBLIC_HOST}` 到 `runtime/agent-runtime.yml`（embedded 不渲染）→ 修数据目录
属主 → `docker compose up -d` → 通过 `docker compose ps -qa kailash-init` + `docker wait`
检查一次性 init 容器的退出码（不依赖固定容器名）。

## 环境文件

- `.env`：团队默认层（镜像引用、端口、非密钥标识），可入 git。
- `.env.local`：机器相关 + 全部 secrets（`init.py` 生成，权限 600，不入 git）。
- 两层叠载顺序 `.env` → `.env.local`，shell 显式 export 同名键优先（与 docker compose 一致）。

## 运维命令

```bash
python3 user.py create <user> <password>   # kailash 用户；full/standard 同步 chisel 并重启隧道
python3 user.py list
python3 backup.py state                    # 配置/状态文件（全停式）
python3 backup.py infra                    # 资源数据 + agent 快照（全停式）
python3 restore.py infra backups/infra/...tar.gz
python3 update-deps.py                     # 镜像巡检（按每个镜像引用解析 registry）
# kailash 业务镜像七钉点必须整组同 tag 升级（lockstep 校验拦单镜像升到新 tag；同 tag 项 = 只刷 digest）：
python3 update-deps.py --apply app=0.10.1 init=0.10.1 agent=0.10.1 cdp-relay=0.10.1 chrome=0.10.1 chisel=0.10.1 camellia=0.10.1   # 校验后改写 .env（不 commit）
```

`update-deps.py` 的钉点清单来自各栈 `stack.json` 的 `image_pins`；registry host、repo、
认证全部从 `.env` 的镜像引用动态推导：内网自建 registry 用 `REGISTRY_USERNAME/REGISTRY_PASSWORD`
（内网 host 默认不走代理，必要时用 `REGISTRY_NO_PROXY_HOSTS` 显式列出），公共 registry
（GHCR / Docker Hub / Elastic）走 Bearer 匿名或 token 流程。

## 公开 artifact

内网版 `.env.example` 走内部 registry；OSS 导出（`export-github.py`）会精确改写三栈 env 为
GHCR 与官方公共镜像，并对 `-tangka` 等内网流过滤做公开化。公开引用保持 tag-only 时由
`update-deps.py --apply` 首次写入目标 registry 的真实 digest——内网 digest 绝不复制到公共 registry。
