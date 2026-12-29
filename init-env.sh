
#!/usr/bin/env bash
set -Eeuo pipefail

PROJECT_DIR="/opt/opentelemetry-cicd-lab"
DEPLOY_USER="deploy"
DEPLOY_HOME="/home/deploy"
AGENT_DIR="$DEPLOY_HOME/jenkins-agent"

echo
echo "===== 1. CREATE DEPLOYMENT USER ====="
echo "Creating the dedicated Linux user used by Jenkins pipelines."

if ! id "$DEPLOY_USER" >/dev/null 2>&1; then
    useradd --create-home --shell /bin/bash "$DEPLOY_USER"
    echo "User created: $DEPLOY_USER"
else
    echo "User already exists: $DEPLOY_USER"
fi

echo
echo "===== 2. CONFIGURE DOCKER ACCESS ====="
echo "Adding the deployment user to the Docker group."

if ! getent group docker >/dev/null 2>&1; then
    groupadd docker
    echo "Docker group created."
fi

usermod -aG docker "$DEPLOY_USER"

id "$DEPLOY_USER"

echo
echo "===== 3. CREATE PROJECT DIRECTORIES ====="
echo "Preparing artifact, deployment and runtime directories."

mkdir -p \
    "$PROJECT_DIR/repository/artifacts/commercelab" \
    "$PROJECT_DIR/repository/deployments/commercelab" \
    "$PROJECT_DIR/runtime/elasticsearch" \
    "$PROJECT_DIR/runtime/logs" \
    "$PROJECT_DIR/runtime/postgres" \
    "$PROJECT_DIR/runtime/volumes" \
    "$AGENT_DIR"

chown -R "$DEPLOY_USER:$DEPLOY_USER" \
    "$PROJECT_DIR/repository" \
    "$PROJECT_DIR/runtime" \
    "$AGENT_DIR"

echo "Directories created."

echo
echo "===== 4. VERIFY REQUIRED SOFTWARE ====="
echo "Checking Java, Maven, Git, Docker and curl."

# Install Maven automatically if it is missing.
if ! command -v mvn >/dev/null 2>&1; then
    echo "Maven is missing. Installing Maven..."

    apt-get update
    apt-get install -y maven
else
    echo "Maven is already installed."
fi

# Verify required commands.
for cmd in java mvn git docker curl; do
    if command -v "$cmd" >/dev/null 2>&1; then
        echo "OK: $cmd is installed."
    else
        echo "ERROR: $cmd is missing."
        exit 1
    fi
done

echo
echo "Java version:"
java -version

echo
echo "Maven version:"
mvn -version

echo
echo "Git version:"
git --version

echo
echo "Docker version:"
docker --version

echo
echo "===== 5. VERIFY DOCKER SERVICE ====="
echo "Checking Docker daemon availability."

if ! docker info >/dev/null 2>&1; then
    echo "ERROR: Docker daemon is not available."
    exit 1
fi

echo "Docker daemon is running."

echo
echo "===== 6. VERIFY DEPLOYMENT USER DOCKER ACCESS ====="
echo "Checking Docker access as the deployment user."

if runuser -u "$DEPLOY_USER" -- docker info >/dev/null 2>&1; then
    echo "OK: Deployment user can access Docker."
else
    echo "ERROR: Deployment user cannot access Docker."
    echo "Check Docker group membership and Docker daemon status."
    exit 1
fi

echo
echo "===== 7. VERIFY COMMERCE APPLICATION ====="
echo "Checking the CommerceLab application source directory."

APP_DIR="$PROJECT_DIR/src/applications/commercelab"

if [[ -d "$APP_DIR" ]]; then
    echo "OK: CommerceLab source directory exists."
else
    echo "ERROR: CommerceLab source directory is missing: $APP_DIR"
    exit 1
fi

if [[ -f "$APP_DIR/pom.xml" ]]; then
    echo "OK: Maven pom.xml found."
else
    echo "ERROR: Maven pom.xml is missing."
    exit 1
fi

echo
echo "===== 8. INITIALIZATION COMPLETE ====="

echo "Project directory: $PROJECT_DIR"
echo "Deployment user: $DEPLOY_USER"
echo "Jenkins agent directory: $AGENT_DIR"

echo
echo "Installed software:"
java -version 2>&1 | head -n 1
mvn -version | head -n 1
git --version
docker --version

echo
echo "Environment initialization completed successfully."

