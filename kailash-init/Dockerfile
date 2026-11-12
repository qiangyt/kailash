#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM python:3.12-alpine

FROM minio/mc:RELEASE.2025-02-15T10-36-16Z AS mc

FROM python:3.12-alpine
RUN apk add --no-cache postgresql-client redis curl bash \
    && pip install --no-cache-dir pymysql==1.1.* cryptography
COPY --from=mc /usr/bin/mc /usr/local/bin/mc

COPY init.py /init.py

COPY target/docker/LICENSE /licenses/LICENSE

USER nobody

ENTRYPOINT ["python3", "/init.py"]
