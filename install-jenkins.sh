
#!/usr/bin/env bash
set -Eeuo pipefail

# ============================================================
# CONFIGURATION
# ============================================================

PROJECT_DIR="/opt/opentelemetry-cicd-lab"
JENKINS_DIR="$PROJECT_DIR/src/cicd/jenkins"
COMPOSE_FILE="$JENKINS_DIR/compose.yaml"

CONTAINER_NAME="opentelemetry-cicd-lab-jenkins"
JENKINS_URL="http://127.0.0.1:8085"

DEPLOY_USER="deploy"
AGENT_NAME="ubuntu-deploy"
AGENT_DIR="/home/deploy/jenkins-agent"

SECRET_DIR="/etc/jenkins-agent"
SECRET_FILE="$SECRET_DIR/agent.env"

GROOVY_SECRET="/var/jenkins_home/secrets/ubuntu-deploy.secret"

START_SCRIPT="/usr/local/bin/jenkins-agent-start"
SERVICE_FILE="/etc/systemd/system/jenkins-agent.service"

# ============================================================
# FUNCTIONS
# ============================================================

step() {
    echo
    echo "===== $1 ====="
}

error() {
    echo "ERROR: $1"
    exit 1
}

# ============================================================
# 1. CHECK SYSTEM REQUIREMENTS
# ============================================================

[[ $EUID -eq 0 ]] || error "Run this script as root."

step "1. CHECK SYSTEM REQUIREMENTS"

for cmd in docker curl java runuser systemctl; do
    command -v "$cmd" >/dev/null 2>&1 ||
        error "$cmd is not installed."
done

[[ -x /usr/bin/java ]] || error "Java not found at /usr/bin/java."

docker info >/dev/null 2>&1 ||
    error "Docker daemon is not available."

docker compose version

echo "OK: System requirements verified."

# ============================================================
# 2. CHECK DEPLOYMENT USER
# ============================================================

step "2. CHECK DEPLOYMENT USER"

id "$DEPLOY_USER" >/dev/null 2>&1 ||
    error "User $DEPLOY_USER does not exist. Run init-env.sh first."

runuser -u "$DEPLOY_USER" -- docker info >/dev/null 2>&1 ||
    error "Deployment user cannot access Docker."

echo "OK: Deployment user can access Docker."

# ============================================================
# 3. VERIFY JENKINS CONFIGURATION
# ============================================================

step "3. VERIFY JENKINS CONFIGURATION"

for file in \
    "$COMPOSE_FILE" \
    "$JENKINS_DIR/Dockerfile" \
    "$JENKINS_DIR/plugins.txt" \
    "$JENKINS_DIR/init.groovy.d/01-configure-jenkins.groovy"
do
    [[ -f "$file" ]] || error "Missing file: $file"
done

for job in activity build deploy observability; do
    [[ -f "$PROJECT_DIR/src/applications/commercelab/jenkins/commercelab-${job}-config.xml" ]] ||
        error "Missing CommerceLab job configuration: $job"
done

docker compose \
    --project-directory "$JENKINS_DIR" \
    -f "$COMPOSE_FILE" \
    config --quiet ||
    error "Invalid Docker Compose configuration."

echo "OK: Jenkins configuration verified."

# ============================================================
# 4. BUILD AND START JENKINS CONTROLLER
# ============================================================

step "4. BUILD AND START JENKINS CONTROLLER"

echo "Building the Jenkins image and starting the Controller."

docker compose \
    --project-directory "$JENKINS_DIR" \
    -f "$COMPOSE_FILE" \
    up -d --build --force-recreate

echo "OK: Jenkins Controller started."

# ============================================================
# 5. WAIT FOR JENKINS INITIALIZATION
# ============================================================

step "5. WAIT FOR JENKINS INITIALIZATION"

READY=0

for attempt in $(seq 1 60); do
    if curl -fsS "$JENKINS_URL/login" >/dev/null 2>&1; then
        READY=1
        break
    fi

    echo "Waiting for Jenkins Controller... ($attempt/60)"
    sleep 5
done

[[ "$READY" -eq 1 ]] ||
    error "Jenkins Controller did not become ready."

echo "OK: Jenkins Controller is responding."

# ============================================================
# 6. WAIT FOR AGENT SECRET
# ============================================================

step "6. WAIT FOR AGENT INITIALIZATION"

SECRET_READY=0

for attempt in $(seq 1 60); do
    if docker exec "$CONTAINER_NAME" \
        test -s "$GROOVY_SECRET" >/dev/null 2>&1; then
        SECRET_READY=1
        break
    fi

    echo "Waiting for Groovy agent initialization... ($attempt/60)"
    sleep 5
done

[[ "$SECRET_READY" -eq 1 ]] ||
    error "Jenkins agent secret was not generated. Check Groovy logs."

echo "OK: Jenkins agent secret is available."

# ============================================================
# 7. INSTALL AGENT SECRET
# ============================================================

step "7. INSTALL AGENT SECRET"

install -d -o root -g root -m 700 "$SECRET_DIR"

TEMP_SECRET="$(mktemp "$SECRET_DIR/agent.XXXXXX")"
trap 'rm -f "$TEMP_SECRET"' EXIT

docker exec "$CONTAINER_NAME" cat "$GROOVY_SECRET" > "$TEMP_SECRET" ||
    error "Unable to retrieve Jenkins agent secret."

JENKINS_SECRET="$(cat "$TEMP_SECRET")"

[[ -n "$JENKINS_SECRET" ]] ||
    error "Retrieved agent secret is empty."

umask 077
printf 'JENKINS_SECRET=%s\n' "$JENKINS_SECRET" > "$SECRET_FILE"

unset JENKINS_SECRET
rm -f "$TEMP_SECRET"
trap - EXIT

chown root:root "$SECRET_FILE"
chmod 600 "$SECRET_FILE"

echo "OK: Agent secret installed securely."

# ============================================================
# 8. PREPARE UBUNTU AGENT
# ============================================================

step "8. PREPARE UBUNTU AGENT"

install -d \
    -o "$DEPLOY_USER" \
    -g "$DEPLOY_USER" \
    "$AGENT_DIR"

echo "Downloading Jenkins agent.jar."

curl -fsSL \
    "$JENKINS_URL/jnlpJars/agent.jar" \
    -o "$AGENT_DIR/agent.jar"

chown "$DEPLOY_USER:$DEPLOY_USER" "$AGENT_DIR/agent.jar"
chmod 644 "$AGENT_DIR/agent.jar"

echo "OK: Agent directory prepared and agent.jar downloaded."

# ============================================================
# 9. CONFIGURE AGENT STARTUP
# ============================================================

step "9. CONFIGURE AGENT STARTUP"

cat > "$START_SCRIPT" <<'EOF'
#!/usr/bin/env bash
set -Eeuo pipefail

exec /usr/bin/java \
    -jar /home/deploy/jenkins-agent/agent.jar \
    -url http://127.0.0.1:8085/ \
    -secret "$JENKINS_SECRET" \
    -name ubuntu-deploy \
    -webSocket \
    -workDir /home/deploy/jenkins-agent
EOF

chmod 755 "$START_SCRIPT"
chown root:root "$START_SCRIPT"

echo "OK: Agent startup script created."

# ============================================================
# 10. CONFIGURE SYSTEMD SERVICE
# ============================================================

step "10. CONFIGURE SYSTEMD SERVICE"

cat > "$SERVICE_FILE" <<EOF
[Unit]
Description=Jenkins Ubuntu Deployment Agent
Wants=network-online.target
After=network-online.target

[Service]
Type=simple
User=$DEPLOY_USER
Group=$DEPLOY_USER
SupplementaryGroups=docker
EnvironmentFile=$SECRET_FILE
ExecStart=$START_SCRIPT
Restart=always
RestartSec=10

[Install]
WantedBy=multi-user.target
EOF

chmod 644 "$SERVICE_FILE"

systemctl daemon-reload
systemctl enable jenkins-agent
systemctl restart jenkins-agent

echo "OK: Jenkins agent systemd service configured."

# ============================================================
# 11. VERIFY AGENT SERVICE
# ============================================================

step "11. VERIFY AGENT SERVICE"

sleep 5

if systemctl is-active --quiet jenkins-agent; then
    echo "OK: Jenkins agent process is running."
else
    journalctl -u jenkins-agent -n 40 --no-pager
    error "Jenkins agent failed to start."
fi

# ============================================================
# COMPLETION
# ============================================================

step "INSTALLATION COMPLETED"

echo "Jenkins Controller: $JENKINS_URL"
echo "Jenkins container: $CONTAINER_NAME"
echo "Jenkins agent: $AGENT_NAME"
echo "Agent service: jenkins-agent"

echo
echo "Useful commands:"
echo "  docker logs -f $CONTAINER_NAME"
echo "  systemctl status jenkins-agent"
echo "  journalctl -u jenkins-agent -f"
echo "  systemctl restart jenkins-agent"

