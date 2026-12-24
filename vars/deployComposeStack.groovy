import java.nio.charset.StandardCharsets
import java.util.Base64

@NonCPS
private String encodeBase64Utf8(String value) {
  return Base64.encoder.encodeToString((value ?: '').getBytes(StandardCharsets.UTF_8))
}

def call(Map config = [:]) {
  def host = config.get('host', '98.88.1.81')
  def remoteDir = config.get('remoteDir', '/opt/compose-lab')
  def composeFile = config.get('composeFile', 'docker/compose-lab/docker-compose.yml')
  def projectName = config.get('projectName', 'devops-learn-jenkins')
  def imageTag = config.get('imageTag') ?: error('deployComposeStack: imageTag is required')

  def sshKeyCredId = config.get('sshKeyCredId', 'web-server-key')
  def knownHostsCredId = config.get('knownHostsCredId', 'web-server-known-hosts')
  def dbUserCredId = config.get('dbUserCredId', 'db-user')
  def dbNameCredId = config.get('dbNameCredId', 'db-name')
  def dbPasswordCredId = config.get('dbPasswordCredId', 'db-password')

  def smokeUrl = config.get('smokeUrl', 'http://127.0.0.1:8090/api/learners')
  def smokePattern = config.get('smokePattern', '"name"[[:space:]]*:[[:space:]]*"John"')
  def maxAttempts = config.get('maxAttempts', 10)
  def sleepSeconds = config.get('sleepSeconds', 2)

  withCredentials([
    string(credentialsId: dbUserCredId, variable: 'DB_USER'),
    string(credentialsId: dbNameCredId, variable: 'DB_NAME'),
    string(credentialsId: dbPasswordCredId, variable: 'DB_PASSWORD'),
    sshUserPrivateKey(credentialsId: sshKeyCredId, keyFileVariable: 'SSH_KEY', usernameVariable: 'SSH_USER'),
    file(credentialsId: knownHostsCredId, variable: 'KNOWN_HOSTS')
  ]) {
    def smokeScript = libraryResource('scripts/smoke_test.sh')
    def tmpScript = ".tmp-smoke-test-${env.BUILD_TAG ?: 'local'}.sh"
    def patternB64 = encodeBase64Utf8(smokePattern as String)

    env.TARGET_HOST = host
    env.REMOTE_DIR = remoteDir
    env.COMPOSE_FILE = composeFile
    env.PROJECT_NAME = projectName
    env.IMAGE_TAG = imageTag
    env.SMOKE_URL = smokeUrl as String
    env.SMOKE_PATTERN_B64 = patternB64
    env.MAX_ATTEMPTS = maxAttempts.toString()
    env.SLEEP_SECONDS = sleepSeconds.toString()
    env.SMOKE_TMP_FILE = tmpScript

    writeFile file: tmpScript, text: smokeScript

    try {
      sh '''
        set -eu
        chmod 700 "${SMOKE_TMP_FILE}"
        SSH_ARGS="-i ${SSH_KEY} -o UserKnownHostsFile=${KNOWN_HOSTS} -o StrictHostKeyChecking=yes"

        ssh ${SSH_ARGS} "${SSH_USER}@${TARGET_HOST}" "mkdir -p ${REMOTE_DIR}"
        scp ${SSH_ARGS} "${COMPOSE_FILE}" "${SSH_USER}@${TARGET_HOST}:${REMOTE_DIR}/docker-compose.yml"

        ssh ${SSH_ARGS} "${SSH_USER}@${TARGET_HOST}" \
          "cat <<'EOF' > ${REMOTE_DIR}/.env
COMPOSE_PROJECT_NAME=${PROJECT_NAME}
IMAGE_TAG=${IMAGE_TAG}
DB_USER=${DB_USER}
DB_NAME=${DB_NAME}
DB_PASSWORD=${DB_PASSWORD}
EOF
chmod 600 ${REMOTE_DIR}/.env && \
cd ${REMOTE_DIR} && \
docker compose -p ${PROJECT_NAME} pull && \
docker compose -p ${PROJECT_NAME} down --remove-orphans && \
docker compose -p ${PROJECT_NAME} -f docker-compose.yml up -d"

        echo "Running post-deployment smoke test..."
        ssh ${SSH_ARGS} "${SSH_USER}@${TARGET_HOST}" \
          "SMOKE_PATTERN_B64='${SMOKE_PATTERN_B64}' bash -s -- '${SMOKE_URL}' '${MAX_ATTEMPTS}' '${SLEEP_SECONDS}'" \
          < "${SMOKE_TMP_FILE}"
      '''
    } finally {
      sh 'rm -f "${SMOKE_TMP_FILE}"'
    }
  }
}
