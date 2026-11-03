#
# Copyright (c) 2026 Yiting Qiang
# SPDX-License-Identifier: BUSL-1.1
#

FROM bellsoft/liberica-openjdk-debian:25

WORKDIR /app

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
    && rm -rf /var/lib/apt/lists/*
ENV LD_LIBRARY_PATH=/opt/mysql-client/lib

COPY target/docker/app.jar /app/app.jar

COPY target/docker/LICENSE /licenses/LICENSE

COPY target/plugins-builtin/ /plugins-builtin/

RUN mkdir -p /plugins
ENV LOADER_PATH=/plugins-builtin,/plugins

RUN groupadd --gid 1000 kailash \
    && useradd --uid 1000 --gid kailash --create-home --shell /usr/sbin/nologin kailash \
    && mkdir -p /data \
    && chown kailash:kailash /data
USER kailash

EXPOSE 18080

ENV SERVER_PORT=18080

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
