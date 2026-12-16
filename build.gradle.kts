plugins {
    id("java")
}

group = "irai.mod.reforge"
version = "1.4.6-hotfix.1"

repositories {
    mavenCentral()
    maven {
        url = uri("https://www.cursemaven.com")
    }
}

dependencies {
    compileOnly(files("libs/HytaleServer.jar"))
    implementation(files("libs/HytaleServer.jar"))
    testImplementation(platform("org.junit:junit-bom:5.10.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    enabled = false
}

tasks.processResources {
    exclude("**/*.json.a")
}

tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    // Build the jar locally by default. Deploy to a live server explicitly
    // because overwriting a loaded mod jar can invalidate its asset zipfs
    // while players are joining.
    destinationDirectory.set(file("build/libs"))
    // The optional Forgified addon owns its code and UI assets.
    exclude("irai/mod/reforge/Commands/CharacterPath*.class")
    exclude("irai/mod/reforge/Entity/Events/CharacterPathStatSystem*.class")
    exclude("irai/mod/reforge/Progression/CharacterPathService*.class")
    exclude("irai/mod/reforge/Progression/CharacterPathEditorService*.class")
    exclude("irai/mod/reforge/UI/CharacterPath*.class")
    exclude("irai/mod/reforge/addon/CharacterPath*.class")
    exclude("irai/mod/reforge/Interactions/CharacterPathStatueInteraction*.class")
    exclude("Common/UI/Custom/SkillTreeIcons/**")
    exclude("Common/UI/Custom/Pages/SkillTree*.png")
    exclude("Common/UI/Custom/Pages/SocketReforge_SkillTree_*")
    exclude("Common/UI/Custom/Pages/Editor/SocketReforge_SkillTree.ui")
    exclude("Common/UI/Custom/Pages/Editor/SocketReforge_SkillTree_*")
    exclude("Server/character_path/skill_tree_editor.json")
    exclude("Server/Item/Recipes/Forgified/**")
    exclude("Server/Item/Items/Furniture/Human/Unique/Furniture_Human_Ruins_Statue.json")
    exclude("Server/Item/Interactions/CharacterPathStatueInteraction.json")
    exclude("Server/Item/RootInteractions/CharacterPathStatueInteraction.json")
}

val forgifiedAddonJar by tasks.registering(Jar::class) {
    group = "build"
    description = "Builds the optional Forgified addon plugin."
    archiveBaseName.set("SocketReforgeForgified")
    archiveVersion.set(project.version.toString())
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    destinationDirectory.set(file("build/libs"))
    from(sourceSets.main.get().output) {
        include("irai/mod/reforge/Commands/CharacterPath*.class")
        include("irai/mod/reforge/Entity/Events/CharacterPathStatSystem*.class")
        include("irai/mod/reforge/Progression/CharacterPathService*.class")
        include("irai/mod/reforge/Progression/CharacterPathEditorService*.class")
        include("irai/mod/reforge/UI/CharacterPath*.class")
        include("irai/mod/reforge/addon/CharacterPathAddonPlugin*.class")
        include("irai/mod/reforge/Interactions/CharacterPathStatueInteraction*.class")
    }
    from("src/main/resources") {
        include("Common/UI/Custom/SkillTreeIcons/**")
        include("Common/UI/Custom/Pages/SkillTree*.png")
        include("Common/UI/Custom/Pages/SocketReforge_SkillTree_*")
        include("Common/UI/Custom/Pages/Editor/SocketReforge_SkillTree.ui")
        include("Common/UI/Custom/Pages/Editor/SocketReforge_SkillTree_*")
        include("Server/Item/Items/Furniture/Human/Unique/Furniture_Human_Ruins_Statue.json")
        include("Server/Item/Recipes/Forgified/**")
        include("Server/Item/Interactions/CharacterPathStatueInteraction.json")
        include("Server/Item/RootInteractions/CharacterPathStatueInteraction.json")
    }
    from("src/main/resources/Server/character_path/skill_tree_editor.json") {
        into("irai/mod/reforge/Progression")
        rename { "default_skill_tree.json" }
    }
    from(file("CharacterPathAddon/manifest.json"))
}

tasks.named("assemble") {
    dependsOn(forgifiedAddonJar)
}

// Task to copy the built mod to the server mods directory
tasks.register<Copy>("copyToServerMods") {
    from(tasks.named<Jar>("jar").map { it.archiveFile })
    from(forgifiedAddonJar.map { it.archiveFile })
    into(file("server/mods"))
    doFirst {
        // Remove the previous addon filename so the server cannot load its stale manifest.
        project.delete(file("server/mods/irai.mod.reforge_CharacterPathAddon.jar"))
    }
    rename { fileName ->
        if (fileName.startsWith("SocketReforgeForgified-")) {
            "irai.mod.reforge_Forgified.jar"
        } else {
            "irai.mod.reforge_SocketReforge.jar"
        }
    }
    // Disable up-to-date check to ensure copy always happens
    outputs.upToDateWhen { false }
    // Ensure this runs after compile tasks so class output is ready before copying.
    mustRunAfter(tasks.compileJava)
    mustRunAfter(tasks.compileTestJava)
}

// Task to copy server resources to server directory
tasks.register<Copy>("copyServerResources") {
    from("src/main/resources/Server")
    into(file("server/Server"))
}

tasks.register("deployToLocalServer") {
    group = "distribution"
    description = "Builds the mod and then copies the jar/resources into the local test server."
    dependsOn("jar", "copyToServerMods", "copyServerResources")
}

// Standalone DynamicFloatingDamageFormatter jars
val dynamicFormatterJar by tasks.registering(Jar::class) {
    archiveBaseName.set("DynamicFloatingDamageFormatter")
    archiveClassifier.set("core")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    destinationDirectory.set(file("build/libs"))
    from(sourceSets.main.get().output) {
        include("irai/mod/DynamicFloatingDamageFormatter/**")
    }
    from("DynamicFloatingDamageFormatter/manifest.json")
}

val dynamicFormatterAdapterJar by tasks.registering(Jar::class) {
    archiveBaseName.set("DynamicFloatingDamageFormatter")
    archiveClassifier.set("with-adapter")
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    destinationDirectory.set(file("build/libs"))
    from(sourceSets.main.get().output) {
        include("irai/mod/DynamicFloatingDamageFormatter/**")
        include("irai/mod/reforge/Entity/Events/DamageNumberEST.class")
        include("irai/mod/reforge/Util/DamageNumberFormatter.class")
    }
    from("DynamicFloatingDamageFormatter/manifest.json")
    from("src/main/resources/Server/Config/DamageNumberConfig.json") {
        into("Server/Config")
    }
}

// Distribution folder with jars + manifest + examples
tasks.register<Copy>("dynamicFormatterDist") {
    dependsOn(dynamicFormatterJar, dynamicFormatterAdapterJar)
    from(dynamicFormatterJar.map { it.archiveFile })
    from(dynamicFormatterAdapterJar.map { it.archiveFile })
    from("DynamicFloatingDamageFormatter/manifest.json")
    from("examples") {
        into("examples")
    }
    from("src/main/resources/Server/Config/DamageNumberConfig.json") {
        into("examples/Server/Config")
    }
    into("dist/DynamicFloatingDamageFormatter")
}
