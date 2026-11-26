#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM bellsoft/liberica-openjdk-debian:25

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates xz-utils \
    && install -d /usr/share/postgresql-common/pgdg \
    && curl -fsSL -o /usr/share/postgresql-common/pgdg/apt.postgresql.org.asc \
        https://www.postgresql.org/media/keys/ACCC4CF8.asc \
    && echo "deb [signed-by=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc] http://apt.postgresql.org/pub/repos/apt bookworm-pgdg main" \
        > /etc/apt/sources.list.d/pgdg.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends postgresql-client-18 \
    && curl -fsSL -o /tmp/mysql-client.tar.xz \
        "https://dev.mysql.com/get/Downloads/MySQL-9.7/mysql-9.7.2-linux-glibc2.28-x86_64-minimal.tar.xz" \
    && mkdir -p /opt/mysql-client \
    && tar -xJf /tmp/mysql-client.tar.xz -C /opt/mysql-client --strip-components=1 \
    && ln -s /opt/mysql-client/bin/mysqldump /usr/local/bin/mysqldump \
    && rm /tmp/mysql-client.tar.xz \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 1000 kailash \
    && useradd --uid 1000 --gid kailash --create-home --shell /usr/sbin/nologin kailash \
    && mkdir -p /data \
    && chown kailash:kailash /data
ENV LD_LIBRARY_PATH=/opt/mysql-client/lib

WORKDIR /app
COPY target/docker/app.jar /app/app.jar
COPY target/docker/LICENSE /licenses/LICENSE

USER kailash
EXPOSE 18081
ENV SERVER_PORT=18081

HEALTHCHECK --interval=10s --timeout=3s --start-period=20s --retries=6 \
  CMD curl -fsS http://localhost:18081/actuator/health || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
