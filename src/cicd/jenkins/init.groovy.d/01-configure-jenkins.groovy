
import jenkins.model.Jenkins
import hudson.tasks.Maven
import hudson.tasks.Maven.MavenInstallation

import hudson.security.HudsonPrivateSecurityRealm
import hudson.security.FullControlOnceLoggedInAuthorizationStrategy

import hudson.model.User
import hudson.model.Node
import hudson.slaves.DumbSlave
import hudson.slaves.JNLPLauncher
import hudson.slaves.RetentionStrategy

import javax.xml.transform.stream.StreamSource
import java.io.StringReader
import java.io.File
import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

println("===== JENKINS INITIAL CONFIGURATION =====")

def jenkins = Jenkins.get()

// ============================================================
// 1. CONFIGURE JENKINS SECURITY
// ============================================================

println("Configuring Jenkins security...")

def securityRealm = jenkins.getSecurityRealm()

if (!(securityRealm instanceof HudsonPrivateSecurityRealm)) {
    securityRealm = new HudsonPrivateSecurityRealm(false)
    jenkins.setSecurityRealm(securityRealm)
    println("HudsonPrivateSecurityRealm configured.")
}

// Create the administrator account if it does not exist.
def adminUser = User.getById("admin", false)

if (adminUser == null) {
    securityRealm.createAccount("admin", "admin")
    adminUser = User.getById("admin", true)
    println("Administrator account created.")
} else {
    println("Administrator account already exists.")
}

// Lab environment only: reset the password on every startup.
adminUser.addProperty(
    HudsonPrivateSecurityRealm.Details.fromPlainPassword("admin")
)

adminUser.save()

println("Administrator password configured.")

// Grant full control to authenticated users.
// Anonymous users are not allowed to read Jenkins.
def authorizationStrategy =
    new FullControlOnceLoggedInAuthorizationStrategy()

authorizationStrategy.setAllowAnonymousRead(false)

jenkins.setAuthorizationStrategy(authorizationStrategy)
jenkins.save()

println("Jenkins security configuration completed.")

// ============================================================
// 2. CONFIGURE MAVEN
// ============================================================

println("Configuring Maven installation...")

def mavenDescriptor =
    jenkins.getDescriptorByType(Maven.DescriptorImpl.class)

def mavenInstallation = new MavenInstallation(
    "Maven3",
    "/usr/share/maven",
    []
)

mavenDescriptor.setInstallations(
    [mavenInstallation] as MavenInstallation[]
)

mavenDescriptor.save()

println("Maven installation configured: Maven3")

// ============================================================
// 3. LOAD COMMERCE LAB JOB CONFIGURATIONS
// ============================================================

println("Loading CommerceLab job configurations...")

def configDirectory = new File(
    "/opt/opentelemetry-cicd-lab/src/applications/commercelab/jenkins"
)

def jobs = [
    "commercelab-activity"      : "commercelab-activity-config.xml",
    "commercelab-build"         : "commercelab-build-config.xml",
    "commercelab-deploy"        : "commercelab-deploy-config.xml",
    "commercelab-observability" : "commercelab-observability-config.xml"
]

// Create missing jobs or update their existing configurations.
jobs.each { jobName, configFileName ->

    println("Processing job: ${jobName}")

    def configFile = new File(configDirectory, configFileName)

    if (!configFile.isFile()) {
        throw new RuntimeException(
            "Missing Jenkins configuration: ${configFile}"
        )
    }

    def xml = configFile.getText("UTF-8")
    def existingJob = jenkins.getItem(jobName)

    if (existingJob == null) {

        jenkins.createProjectFromXML(
            jobName,
            new ByteArrayInputStream(xml.getBytes("UTF-8"))
        )

        println("Created job: ${jobName}")

    } else {

        existingJob.updateByXml(
            new StreamSource(new StringReader(xml))
        )

        existingJob.save()

        println("Updated job: ${jobName}")
    }
}

println("CommerceLab jobs configured.")

// ============================================================
// 4. CONFIGURE UBUNTU DEPLOYMENT AGENT
// ============================================================

println("Configuring Ubuntu deployment agent...")

def agentName = "ubuntu-deploy"
def agentDescription = "Ubuntu deployment agent"
def agentRemoteFS = "/home/deploy/jenkins-agent"
def agentLabels = "ubuntu-deploy"

def agent = jenkins.getNode(agentName)

if (agent == null) {

    agent = new DumbSlave(
        agentName,
        agentDescription,
        agentRemoteFS,
        "2",
        Node.Mode.NORMAL,
        agentLabels,
        new JNLPLauncher(),
        new RetentionStrategy.Always(),
        new LinkedList()
    )

    jenkins.addNode(agent)

    println("Created Jenkins agent: ${agentName}")

} else {

    println("Jenkins agent already exists: ${agentName}")

    // Update the existing node configuration.
    agent.setNodeDescription(agentDescription)
    agent.setRemoteFS(agentRemoteFS)
    agent.setNumExecutors(2)
    agent.setMode(Node.Mode.NORMAL)
    agent.setLabelString(agentLabels)

    agent.save()
}

// Wait for Jenkins to initialize the agent computer.
def computer = null

for (int attempt = 1; attempt <= 30; attempt++) {

    computer = jenkins.getComputer(agentName)

    if (computer != null) {
        break
    }

    sleep(1000)
}

if (computer == null) {
    throw new RuntimeException(
        "Unable to initialize Jenkins agent computer: ${agentName}"
    )
}

// Retrieve the inbound agent secret.
def agentSecret = computer.getJnlpMac()

if (agentSecret == null || agentSecret.trim().isEmpty()) {
    throw new RuntimeException(
        "Unable to retrieve secret for agent: ${agentName}"
    )
}

// Export the secret into Jenkins persistent home.
def secretDirectory = new File(
    jenkins.getRootDir(),
    "secrets"
)

if (!secretDirectory.exists() && !secretDirectory.mkdirs()) {
    throw new RuntimeException(
        "Unable to create Jenkins secret directory."
    )
}

def secretFile = new File(
    secretDirectory,
    "ubuntu-deploy.secret"
)

Files.write(
    secretFile.toPath(),
    agentSecret.getBytes("UTF-8")
)

Files.setPosixFilePermissions(
    secretFile.toPath(),
    PosixFilePermissions.fromString("rw-------")
)

println("Agent secret exported successfully.")
println("Ubuntu deployment agent configured.")

jenkins.save()

println("===== JENKINS INITIAL CONFIGURATION COMPLETED =====")

