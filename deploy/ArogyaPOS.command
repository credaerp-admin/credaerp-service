#!/bin/bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
INSTALL_DIR="$HOME/ArogyaPOS"
DESKTOP_DIR="$HOME/Desktop"
APP_JAR_NAME="ArogyaPOS.jar"
CONFIG_TEMPLATE_NAME="config.template.properties"
UPDATE_FILE_NAME="medicines_update.csv"
PG_PORT="${AROGYAPOS_PG_PORT:-5432}"

info() {
    printf '[ArogyaPOS] %s\n' "$1"
}

warn() {
    printf '[ArogyaPOS] WARNING: %s\n' "$1" >&2
}

fail() {
    printf '[ArogyaPOS] ERROR: %s\n' "$1" >&2
    exit 1
}

resolve_bundle_jar() {
    local candidate
    for candidate in \
        "$SCRIPT_DIR/$APP_JAR_NAME" \
        "$SCRIPT_DIR/target/pos-1.0-SNAPSHOT.jar"
    do
        if [[ -f "$candidate" ]]; then
            printf '%s\n' "$candidate"
            return 0
        fi
    done
    return 1
}

copy_dir_contents() {
    local source_dir="$1"
    local target_dir="$2"
    mkdir -p "$target_dir"
    cp -R "$source_dir/." "$target_dir/"
}

ensure_config() {
    local config_file="$INSTALL_DIR/config.properties"
    if [[ -f "$config_file" ]]; then
        return 0
    fi

    if [[ -f "$INSTALL_DIR/$CONFIG_TEMPLATE_NAME" ]]; then
        cp "$INSTALL_DIR/$CONFIG_TEMPLATE_NAME" "$config_file"
    else
        cat > "$config_file" <<'EOF'
db.url=jdbc:postgresql://localhost:5432/pos_db
db.user=postgres
db.password=
db.pool.maxSize=10
db.pool.minIdle=2
db.pool.connectionTimeout=30000
db.pool.idleTimeout=600000
db.pool.maxLifetime=1800000
app.name=ArogyaPOS
EOF
    fi
    chmod 600 "$config_file" 2>/dev/null || true
}

stage_medicine_update() {
    local source_file=""
    local candidate
    local staged_stamp
    for candidate in \
        "$SCRIPT_DIR/medicines_update.csv" \
        "$SCRIPT_DIR/medicine_master_update.csv" \
        "$SCRIPT_DIR/govt_medicines_update.csv"
    do
        if [[ -f "$candidate" ]]; then
            source_file="$candidate"
            break
        fi
    done

    if [[ -z "$source_file" ]]; then
        return 0
    fi

    mkdir -p "$INSTALL_DIR/updates"
    cp "$source_file" "$INSTALL_DIR/updates/$UPDATE_FILE_NAME"
    info "Staged medicine catalog update into $INSTALL_DIR/updates/$UPDATE_FILE_NAME"
    if [[ "$SCRIPT_DIR" == "$INSTALL_DIR" && "$source_file" != "$INSTALL_DIR/updates/$UPDATE_FILE_NAME" ]]; then
        staged_stamp="$(date +%Y%m%d-%H%M%S)"
        mv "$source_file" "${source_file%.csv}_staged_$staged_stamp.csv" 2>/dev/null || true
    fi
}

sync_bundle_into_install() {
    local bundle_jar=""
    mkdir -p "$INSTALL_DIR" "$INSTALL_DIR/backups" "$INSTALL_DIR/docs" "$INSTALL_DIR/updates"

    bundle_jar="$(resolve_bundle_jar || true)"
    if [[ -n "$bundle_jar" ]]; then
        if [[ -f "$INSTALL_DIR/$APP_JAR_NAME" ]] && ! cmp -s "$bundle_jar" "$INSTALL_DIR/$APP_JAR_NAME"; then
            pkill -f "$APP_JAR_NAME" >/dev/null 2>&1 || true
            cp "$INSTALL_DIR/$APP_JAR_NAME" "$INSTALL_DIR/backups/ArogyaPOS-$(date +%Y%m%d-%H%M%S).jar"
        fi
        if [[ "$bundle_jar" != "$INSTALL_DIR/$APP_JAR_NAME" ]]; then
            cp "$bundle_jar" "$INSTALL_DIR/$APP_JAR_NAME"
        fi
    elif [[ ! -f "$INSTALL_DIR/$APP_JAR_NAME" ]]; then
        fail "ArogyaPOS.jar not found. Build a release bundle first."
    fi

    if [[ -f "$SCRIPT_DIR/$CONFIG_TEMPLATE_NAME" && "$SCRIPT_DIR/$CONFIG_TEMPLATE_NAME" != "$INSTALL_DIR/$CONFIG_TEMPLATE_NAME" ]]; then
        cp "$SCRIPT_DIR/$CONFIG_TEMPLATE_NAME" "$INSTALL_DIR/$CONFIG_TEMPLATE_NAME"
    fi

    if [[ -d "$SCRIPT_DIR/docs" && "$SCRIPT_DIR/docs" != "$INSTALL_DIR/docs" ]]; then
        copy_dir_contents "$SCRIPT_DIR/docs" "$INSTALL_DIR/docs"
    fi

    if [[ -d "$SCRIPT_DIR/assets" && "$SCRIPT_DIR/assets" != "$INSTALL_DIR/assets" ]]; then
        copy_dir_contents "$SCRIPT_DIR/assets" "$INSTALL_DIR/assets"
    fi

    if [[ -d "$SCRIPT_DIR/runtime" && "$SCRIPT_DIR/runtime" != "$INSTALL_DIR/runtime" ]]; then
        copy_dir_contents "$SCRIPT_DIR/runtime" "$INSTALL_DIR/runtime"
    fi

    if [[ -f "$SCRIPT_DIR/ArogyaPOS.command" && "$SCRIPT_DIR/ArogyaPOS.command" != "$INSTALL_DIR/ArogyaPOS.command" ]]; then
        cp "$SCRIPT_DIR/ArogyaPOS.command" "$INSTALL_DIR/ArogyaPOS.command"
        chmod +x "$INSTALL_DIR/ArogyaPOS.command"
    fi

    if [[ -f "$SCRIPT_DIR/ArogyaPOS.bat" && "$SCRIPT_DIR/ArogyaPOS.bat" != "$INSTALL_DIR/ArogyaPOS.bat" ]]; then
        cp "$SCRIPT_DIR/ArogyaPOS.bat" "$INSTALL_DIR/ArogyaPOS.bat"
    fi

    ensure_config
    stage_medicine_update
}

create_desktop_launcher() {
    local launcher_path="$DESKTOP_DIR/ArogyaPOS.command"
    mkdir -p "$DESKTOP_DIR"
    cat > "$launcher_path" <<EOF
#!/bin/bash
cd "$INSTALL_DIR"
./ArogyaPOS.command
EOF
    chmod +x "$launcher_path"
}

resolve_java_cmd() {
    if [[ -x "$INSTALL_DIR/runtime/java/bin/java" ]]; then
        printf '%s\n' "$INSTALL_DIR/runtime/java/bin/java"
        return 0
    fi
    if [[ -x "$INSTALL_DIR/runtime/java/Contents/Home/bin/java" ]]; then
        printf '%s\n' "$INSTALL_DIR/runtime/java/Contents/Home/bin/java"
        return 0
    fi
    if command -v java >/dev/null 2>&1; then
        command -v java
        return 0
    fi
    return 1
}

resolve_pg_tools() {
    if [[ -x "$INSTALL_DIR/runtime/pgsql/bin/psql" ]]; then
        PSQL_CMD="$INSTALL_DIR/runtime/pgsql/bin/psql"
        PG_CTL_CMD="$INSTALL_DIR/runtime/pgsql/bin/pg_ctl"
        INITDB_CMD="$INSTALL_DIR/runtime/pgsql/bin/initdb"
        CREATEDB_CMD="$INSTALL_DIR/runtime/pgsql/bin/createdb"
        return 0
    fi

    if command -v psql >/dev/null 2>&1; then
        PSQL_CMD="$(command -v psql)"
        local pg_bin_dir
        pg_bin_dir="$(dirname "$PSQL_CMD")"
        PG_CTL_CMD="$pg_bin_dir/pg_ctl"
        INITDB_CMD="$pg_bin_dir/initdb"
        CREATEDB_CMD="$pg_bin_dir/createdb"
        return 0
    fi

    return 1
}

ensure_database() {
    local pg_data_dir="$INSTALL_DIR/pgdata"
    local ready=false
    local attempt

    PSQL_CMD=""
    PG_CTL_CMD=""
    INITDB_CMD=""
    CREATEDB_CMD=""
    resolve_pg_tools || true

    if [[ -x "${INITDB_CMD:-}" && ! -d "$pg_data_dir/base" && "$INITDB_CMD" == "$INSTALL_DIR/runtime/pgsql/bin/initdb" ]]; then
        mkdir -p "$pg_data_dir"
        "$INITDB_CMD" -D "$pg_data_dir" -U postgres -A trust >/dev/null 2>&1 || warn "Bundled PostgreSQL initialization failed."
    fi

    if [[ -x "${PG_CTL_CMD:-}" && -d "$pg_data_dir/base" && "$PG_CTL_CMD" == "$INSTALL_DIR/runtime/pgsql/bin/pg_ctl" ]]; then
        if ! "$PG_CTL_CMD" status -D "$pg_data_dir" >/dev/null 2>&1; then
            "$PG_CTL_CMD" start -D "$pg_data_dir" -l "$INSTALL_DIR/pgsql.log" -o "-p $PG_PORT" -w >/dev/null 2>&1 || warn "Bundled PostgreSQL could not be started."
        fi
    fi

    if [[ -z "${PSQL_CMD:-}" || ! -x "$PSQL_CMD" ]]; then
        warn "PostgreSQL tools were not found. Ensure PostgreSQL is installed or ship the full bundle."
        return 0
    fi

    for attempt in 1 2 3 4 5; do
        if "$PSQL_CMD" -h localhost -p "$PG_PORT" -U postgres -c "SELECT 1;" >/dev/null 2>&1; then
            ready=true
            break
        fi
        sleep 1
    done

    if [[ "$ready" != "true" ]]; then
        warn "PostgreSQL is not reachable on localhost:$PG_PORT. Fix the database if the app cannot connect."
        return 0
    fi

    if ! "$PSQL_CMD" -h localhost -p "$PG_PORT" -U postgres -lqt 2>/dev/null | cut -d'|' -f1 | grep -qw "pos_db"; then
        if [[ -x "${CREATEDB_CMD:-}" ]]; then
            "$CREATEDB_CMD" -h localhost -p "$PG_PORT" -U postgres pos_db >/dev/null 2>&1 || warn "Could not create database pos_db automatically."
        else
            warn "createdb was not found. Create database pos_db manually if this is a new machine."
        fi
    fi
}

launch_app() {
    local java_cmd
    local java_major
    java_cmd="$(resolve_java_cmd || true)"
    if [[ -z "$java_cmd" ]]; then
        fail "Java 25 was not found. Use a full bundle or install Java 25 first."
    fi
    java_major="$("$java_cmd" -version 2>&1 | awk -F '[\".]' '/version/ {print $2; exit}')"
    if [[ -z "$java_major" || "$java_major" -lt 25 ]]; then
        fail "Java 25 is required. Current Java is too old: $("$java_cmd" -version 2>&1 | head -1)"
    fi

    cd "$INSTALL_DIR"
    exec "$java_cmd" -Xms256m -Xmx1024m -XX:+UseG1GC -jar "$APP_JAR_NAME"
}

sync_bundle_into_install
create_desktop_launcher
ensure_database
launch_app
