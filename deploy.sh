#!/bin/bash
# 一键升级部署：拉代码 -> 补齐/校验 .env -> 起基础设施 -> 按库内实际状态执行增量 SQL -> 打包 -> 重建 app 容器
# 在服务器仓库根目录执行：bash deploy.sh
set -euo pipefail
cd "$(dirname "$0")"

APP_CONTAINER=aedium-app
JAR=target/aedium-backend-0.0.1-SNAPSHOT.jar
REQUIRED_KEYS=(
    MYSQL_ROOT_PASSWORD
    OSS_ACCESS_KEY_ID
    OSS_ACCESS_KEY_SECRET
    FRANK_API_ACCESS_KEY_ID
    FRANK_API_ACCESS_KEY_SECRET
    FRANK_API_BASE_URL
    AGENT_LLM_API_KEY
)

log()  { echo "[INFO] $*"; }
ok()   { echo "[OK] $*"; }
die()  { echo "[ERROR] $*" >&2; exit 1; }

if docker compose version >/dev/null 2>&1; then
    COMPOSE=(docker compose)
elif command -v docker-compose >/dev/null 2>&1; then
    COMPOSE=(docker-compose)
else
    die "Docker Compose 未安装（docker compose 插件或 docker-compose 均可）"
fi
command -v docker >/dev/null 2>&1 || die "Docker 未安装"
command -v mvn    >/dev/null 2>&1 || die "Maven 未安装"
command -v git    >/dev/null 2>&1 || die "git 未安装"
[ -f "$HOME/.m2/settings.xml" ] || die "缺少 $HOME/.m2/settings.xml（GitHub Packages 认证），配置后再跑"

env_value() { sed -n "s/^$1=//p" .env | head -1; }

env_set() {
    NEWVAL="$2" awk -v k="$1" \
        '{ if (index($0, k "=") == 1) print k "=" ENVIRON["NEWVAL"]; else print }' \
        .env > .env.tmp && mv .env.tmp .env
    chmod 600 .env
}

sync_env() {
    if [ ! -f .env ]; then
        cp .env.example .env
        chmod 600 .env
        log ".env 不存在，已从 .env.example 创建"
    fi
    local line key added=0
    while IFS= read -r line; do
        key=${line%%=*}
        [[ $key =~ ^[A-Z0-9_]+$ ]] || continue
        if ! grep -q "^$key=" .env; then
            printf '%s\n' "$line" >> .env
            added=$((added + 1))
            log "补充新增配置项: $key（默认值来自 .env.example）"
        fi
    done < .env.example
    [ "$added" -eq 0 ] && log ".env 配置项已齐全"

    local val
    for key in "${REQUIRED_KEYS[@]}"; do
        val=$(env_value "$key")
        if [ -n "$val" ] && [[ ! $val =~ ^your_ ]] && [ "$val" != "xxx" ]; then
            continue
        fi
        [ -t 0 ] || die ".env 中 $key 为空或仍是占位值，且当前无交互终端；编辑 .env 填好 $key 后重跑"
        if ! read -r -s -p "请输入 $key（输入不回显）: " val; then
            echo
            die "读取 $key 输入失败（EOF/中断）；编辑 .env 填好后重跑"
        fi
        echo
        [ -n "$val" ] || die "$key 不能为空"
        env_set "$key" "$val"
        ok "$key 已写入 .env"
    done
}

pull_code() {
    # 未跟踪文件（如 .env.bak）不挡 ff-only 合并，只检查已跟踪修改
    [ -z "$(git status --porcelain --untracked-files=no)" ] || die "服务器工作区有已跟踪文件的未提交修改，先处理后再部署"
    git fetch origin
    local incoming
    incoming=$(git log --oneline HEAD..FETCH_HEAD)
    if [ -z "$incoming" ]; then
        log "代码已是最新（$(git rev-parse --short HEAD)）"
    else
        log "本次更新提交:"
        echo "$incoming"
        git merge --ff-only FETCH_HEAD
        ok "代码已更新到 $(git rev-parse --short HEAD)"
    fi
}

mysql_exec() {
    docker exec -i -e MYSQL_PWD="$MYSQL_ROOT_PASSWORD" "$MYSQL_CID" \
        mysql --default-character-set=utf8mb4 -uroot aedium "$@"
}

# 探针：脚本首条 DDL 的对象（表或列）是否已存在，以库内实际状态判断是否执行过
probe_of() {
    awk '
        /CREATE TABLE/ { if (match($0, /`[^`]+`/)) { print "table " substr($0, RSTART+1, RLENGTH-2); exit } }
        /ALTER TABLE/  { if (match($0, /`[^`]+`/)) tbl = substr($0, RSTART+1, RLENGTH-2) }
        /ADD COLUMN/   { if (tbl != "" && match($0, /`[^`]+`/)) { print "column " tbl " " substr($0, RSTART+1, RLENGTH-2); exit } }
    ' "$1"
}

object_exists() {
    local kind=$1 name=$2 col=${3:-} n
    [[ $name =~ ^[A-Za-z0-9_]+$ ]] || die "非法对象名: $name"
    if [ "$kind" = table ]; then
        n=$(mysql_exec -N -B -e "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='$name';")
    else
        [[ $col =~ ^[A-Za-z0-9_]+$ ]] || die "非法列名: $col"
        n=$(mysql_exec -N -B -e "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND table_name='$name' AND column_name='$col';")
    fi
    [ "$n" -ge 1 ]
}

apply_sql() {
    local f probe kind name col
    for f in $(ls sql/V*.sql | sort -V); do
        probe=$(probe_of "$f")
        [ -n "$probe" ] || die "$f 首条 DDL 不是 CREATE TABLE / ALTER ADD COLUMN，无法自动判断，请手动执行"
        read -r kind name col <<< "$probe"
        if object_exists "$kind" "$name" "$col"; then
            log "跳过 $f（${name}${col:+.$col} 已存在）"
        else
            log "执行 $f"
            mysql_exec < "$f"
            object_exists "$kind" "$name" "$col" || die "$f 执行后探针对象仍不存在，请检查"
            ok "$f 完成"
        fi
    done
}

start_infra() {
    "${COMPOSE[@]}" up -d mysql-container redis-container es-container
    MYSQL_CID=$("${COMPOSE[@]}" ps -q mysql-container)
    [ -n "$MYSQL_CID" ] || die "mysql 容器未启动"
    local i status
    for i in $(seq 1 60); do
        status=$(docker inspect -f '{{.State.Health.Status}}' "$MYSQL_CID" 2>/dev/null || echo starting)
        [ "$status" = healthy ] && break
        sleep 2
    done
    [ "$status" = healthy ] || die "mysql 容器 120s 内未 healthy"
    # mysql:8 首次初始化期间临时库也能通过 healthcheck；等初始化收尾（第二条 ready for connections）或 init 表已落库
    local n ready=0
    for i in $(seq 1 90); do
        n=$(docker logs "$MYSQL_CID" 2>&1 | grep -c 'ready for connections' || true)
        if object_exists table user || [ "$n" -ge 2 ]; then ready=1; break; fi
        sleep 2
    done
    [ "$ready" -eq 1 ] || die "mysql 初始化 180s 内未完成，请查看 docker logs $MYSQL_CID"
    ok "mysql/redis/es 就绪"
}

build_and_restart() {
    log "打包（跳过测试）"
    mvn clean package -DskipTests
    [ -f "$JAR" ] || die "打包失败，未找到 $JAR"
    ok "打包成功"
    log "重建并重启 app 容器（mysql/redis/es 不动）"
    "${COMPOSE[@]}" up -d --build --force-recreate app-container
}

verify() {
    local cid i
    cid=$("${COMPOSE[@]}" ps -q app-container)
    for i in $(seq 1 90); do
        if docker logs "$cid" 2>&1 | grep -q 'Started AediumBackendApplication'; then
            ok "应用启动成功"
            "${COMPOSE[@]}" ps
            echo ""
            echo "访问地址: http://localhost:8081"
            echo "查看日志: ${COMPOSE[*]} logs -f app-container"
            return
        fi
        sleep 2
    done
    docker logs --tail 50 "$cid" >&2
    die "180s 内未见启动成功日志，以上为最后日志"
}

main() {
    echo "=========================================="
    echo "  Aedium Backend 一键升级部署"
    echo "=========================================="
    pull_code
    sync_env
    MYSQL_ROOT_PASSWORD=$(env_value MYSQL_ROOT_PASSWORD)
    start_infra
    apply_sql
    build_and_restart
    verify
}

main