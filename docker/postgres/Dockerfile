FROM postgis/postgis:16-3.5

ARG PGVECTOR_VERSION=0.8.0

RUN for source in /etc/apt/sources.list /etc/apt/sources.list.d/*.list; do \
        if [ -f "$source" ]; then \
            sed -i \
                -e 's|apt.postgresql.org/pub/repos/apt|apt-archive.postgresql.org/pub/repos/apt|g' \
                -e 's|security.debian.org/debian-security|archive.debian.org/debian-security|g' \
                -e 's|deb.debian.org/debian-security|archive.debian.org/debian-security|g' \
                "$source"; \
        fi; \
    done \
    && apt-get -o Acquire::Check-Valid-Until=false update \
    && apt-get install -y --no-install-recommends \
        build-essential \
        ca-certificates \
        git \
        postgresql-server-dev-16 \
    && git clone --depth 1 --branch "v${PGVECTOR_VERSION}" https://github.com/pgvector/pgvector.git /tmp/pgvector \
    && make -C /tmp/pgvector \
    && make -C /tmp/pgvector install \
    && rm -rf /tmp/pgvector \
    && apt-get purge -y --auto-remove build-essential git postgresql-server-dev-16 \
    && rm -rf /var/lib/apt/lists/*

COPY init/01_runtime_roles.sh /docker-entrypoint-initdb.d/01_runtime_roles.sh
RUN chmod 0755 /docker-entrypoint-initdb.d/01_runtime_roles.sh