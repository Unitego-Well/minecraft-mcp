plugins {
    `java-library`
    alias(libs.plugins.moddev)
}

group = "xyz.langyo"
version = "0.4.0"

java.toolchain.languageVersion = JavaLanguageVersion.of(25)

val agent = sourceSets.create("agent") {
    java.srcDir("packages/agent/src/main/java")
}

repositories {
    mavenCentral()
}

sourceSets.main {
    java.srcDirs("packages/common/src/main/java", "packages/mods/26.1.2/neoforge/src/main/java")
    resources.srcDirs("packages/common/src/main/resources", "packages/mods/26.1.2/neoforge/src/main/resources")
}

dependencies {
    jarJar("org.java-websocket:Java-WebSocket:[1.5.4,1.6)") {
        version { strictly("1.5.4") }
    }?.let { implementation(it) }
}

neoForge {
    version = libs.versions.neoforge.get()
    runs {
        create("client") {
            client()
            gameDirectory.set(layout.projectDirectory.dir("run/client"))
        }
    }
    mods {
        register("mcpmod") {
            sourceSet(sourceSets.main.get())
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
}

val agentJar = tasks.register<Jar>("agentJar") {
    group = "minecraft mcp"
    description = "Build the Java 25 startup agent without mod descriptors or loader dependencies"
    archiveClassifier.set("agent")
    manifest.attributes("Premain-Class" to "org.unitego.mcp.agent.MinecraftAgent",
        "Implementation-Version" to project.version)
    from(agent.output)
    // Load the runtime against the game's class loader, including launcher-created child loaders.
    from(sourceSets.main.get().output) {
        include("xyz/langyo/minecraft/mcp/common/**", "xyz/langyo/minecraft/mcp/mod/util/client/control/**")
        into("runtime")
    }
    from("LICENSE-MIT", "LICENSE-APACHE", "LICENSE-CC0")
}

tasks.jar {
    exclude("**/AgentRuntime.class")
    from("LICENSE-MIT", "LICENSE-APACHE", "LICENSE-CC0")
}

tasks.assemble { dependsOn(agentJar) }

val bridgeDirectory = layout.projectDirectory.dir("packages/minecraft-mod-mcp")
val npmCommand = if (System.getProperty("os.name").startsWith("Windows")) {
    listOf("cmd", "/d", "/c", "npm")
} else {
    listOf("npm")
}

val installBridge = tasks.register<Exec>("installBridge") {
    group = "minecraft mcp"
    description = "Installs the pinned Minecraft MCP bridge dependencies"
    workingDir(bridgeDirectory)
    commandLine(npmCommand + listOf("ci", "--ignore-scripts", "--no-audit", "--no-fund"))
    inputs.file(bridgeDirectory.file("package.json"))
    outputs.dir(bridgeDirectory.dir("node_modules"))
    inputs.file(bridgeDirectory.file("package-lock.json"))
}

tasks.register<Exec>("buildBridge") {
    group = "minecraft mcp"
    description = "Builds the project-local Minecraft MCP stdio bridge"
    dependsOn(installBridge)
    workingDir(bridgeDirectory)
    commandLine(npmCommand + listOf("run", "build"))
    inputs.dir(bridgeDirectory.dir("src"))
    inputs.dir(bridgeDirectory.dir("scripts"))
    inputs.files(bridgeDirectory.file("package-lock.json"), bridgeDirectory.file("tsconfig.json"))
    inputs.file(bridgeDirectory.file("tsup.config.ts"))
    outputs.dir(bridgeDirectory.dir("dist"))
}

tasks.register<Sync>("packageConsumerBridge") {
    group = "minecraft mcp"
    description = "Packages the self-contained bridge for Git-distributed consumers"
    dependsOn("buildBridge")
    from(bridgeDirectory.dir("dist")) { include("*.js"); into("dist") }
    from(bridgeDirectory.file("package.json"))
    from(layout.projectDirectory.file("LICENSE-MIT"))
    from(layout.projectDirectory.file("LICENSE-APACHE"))
    from(layout.projectDirectory.file("LICENSE-CC0"))
    into(layout.buildDirectory.dir("consumer-bridge"))
}

tasks.register<Exec>("checkBridge") {
    group = "minecraft mcp"
    description = "Checks the project-local Minecraft MCP TypeScript sources"
    dependsOn(installBridge)
    workingDir(bridgeDirectory)
    commandLine(npmCommand + listOf("run", "lint"))
}

tasks.register<Exec>("probeBridge") {
    group = "minecraft mcp"
    description = "Checks the compiled MCP bridge tool discovery through stdio"
    dependsOn("buildBridge")
    workingDir(bridgeDirectory)
    commandLine(npmCommand + listOf("run", "check:tools"))
}

tasks.register<Copy>("importIcons") {
    group = "minecraft mcp"
    description = "Imports the original MCP icon assets without replacing existing files"
    val iconNames = listOf("resume.png", "transfer.png")
    val iconSource = providers.gradleProperty("mcp.iconSource")
    val sourceDirectory = layout.projectDirectory.dir(iconSource.orElse("missing-icon-source").get())
    val targetDirectory = layout.projectDirectory
        .dir("packages/common/src/main/resources/assets/mcpmod/icons")
    from(sourceDirectory) {
        include(iconNames)
    }
    into(targetDirectory)
    doFirst {
        check(iconSource.isPresent && iconNames.all { sourceDirectory.file(it).asFile.isFile }) {
            "Set -Pmcp.iconSource to a directory containing resume.png and transfer.png."
        }
        check(iconNames.none { targetDirectory.file(it).asFile.exists() }) {
            "MCP icon imports do not overwrite existing assets."
        }
    }
}
