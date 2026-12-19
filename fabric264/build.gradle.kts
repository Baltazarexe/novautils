plugins {
    alias(libs.plugins.fabric.loom)
    id("maven-publish")
}

version = "0.3.1"
group = "dev.novautils"

base {
    archivesName = "novautils-fabric-26.4.1"
}

repositories {
    mavenCentral()
}

// Same approach as fabric262: common/ is copied into build/, minus the files that differ on MC 26.4,
// which come from overrides/ (EspRender: pipelines per variant and OIT stage; HitColor and its
// accessor: the overlay texture is GPU-only; ContainerScreenMixin: slots are widgets now).
//
// 26.4 also dropped the mouse and partial-tick arguments from Screen#extractRenderState and
// #extractBackground (they come from GuiGraphicsExtractor now). Rather than keep a second copy of
// every screen, the few lines that differ are rewritten while copying; each replacement must
// match, so a change to those lines in common/ fails the build here instead of slipping through.
val screenRewrites = listOf(
    "public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {" to
        "public void extractRenderState(GuiGraphicsExtractor g) { int mouseX = g.mouseX(), mouseY = g.mouseY(); float delta = g.deltaTracker().getGameTimeDeltaPartialTick(false);",
    "public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {" to
        "public void extractBackground(GuiGraphicsExtractor g) {",
    "super.extractRenderState(g, mouseX, mouseY, delta);" to "super.extractRenderState(g);",
    "net.minecraft.client.gui.screens.inventory.InventoryScreen.extractEntityInInventoryFollowsMouse(g," to
        "net.minecraft.client.gui.screens.social.EntityPortraitWidget.extractEntityInInventoryFollowsMouse(g,",
    ", 30, 0.0625f, mouseX, mouseY, e);" to ", 30, 0.0625f, e);",
)
val overrideFiles = listOf(
    "dev/novautils/utils/EspRender.java",
    "dev/novautils/modules/render/HitColor.java",
    "dev/novautils/mixin/OverlayTextureAccessor.java",
    "dev/novautils/mixin/ContainerScreenMixin.java",
)

val stageCommonSrc = tasks.register<Sync>("stageCommonSrc") {
    from("../common/src/main/java") {
        overrideFiles.forEach { exclude(it) }
        filesMatching("dev/novautils/gui/screens/*.java") {
            filter { line -> screenRewrites.fold(line) { acc, (from, to) -> acc.replace(from, to) } }
        }
    }
    from("overrides") {
        overrideFiles.forEach { include(it) }
    }
    into(layout.buildDirectory.dir("generated/commonSrc"))
    doLast {
        val screens = destinationDir.resolve("dev/novautils/gui/screens")
        val text = screens.listFiles()!!.filter { it.extension == "java" }.joinToString("\n") { it.readText() }
        screenRewrites.forEach { (from, to) ->
            check(!text.contains(from) && text.contains(to)) { "26.4 screen rewrite did not apply: $from" }
        }
    }
}

// The ESP glow post effect (entity_outline.json) names its vertex shader; 26.4 renamed
// core/screenquad to core/screentriangle.
val outlinePostEffect = "assets/minecraft/post_effect/entity_outline.json"
val stageCommonResources = tasks.register<Sync>("stageCommonResources") {
    from("../common/src/main/resources") {
        filesMatching(outlinePostEffect) {
            filter { line -> line.replace("\"minecraft:core/screenquad\"", "\"minecraft:core/screentriangle\"") }
        }
    }
    into(layout.buildDirectory.dir("generated/commonResources"))
    doLast {
        val text = destinationDir.resolve(outlinePostEffect).readText()
        check(!text.contains("core/screenquad") && text.contains("core/screentriangle")) { "26.4 post effect rewrite did not apply" }
    }
}

sourceSets {
    main {
        java.srcDir(stageCommonSrc.map { it.destinationDir })
        resources.srcDir(stageCommonResources.map { it.destinationDir })
    }
}

dependencies {
    minecraft(libs.minecraft264)
    implementation(libs.fabric.loader264)
    implementation(libs.fabric.api264)
}

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(libs.versions.jdk.get().toInt()))
    }

    withSourcesJar()
}

// Fabric client gametest (see src/main/java/dev/novautils/test/NovaClientGameTest.java)
fabricApi {
    configureTests {
        createSourceSet = false
        modId = "novautils"
        enableGameTests = false
        enableClientGameTests = true
        eula = true
        clearRunDirectory = true
    }
}

tasks {
    processResources {
        val propertyMap = mapOf(
            "version" to project.version,
            "minecraft_version" to "~${libs.versions.minecraft264.get()}",
            "loader_version" to libs.versions.fabric.loader264.get(),
            "jdk_version" to libs.versions.jdk.get()
        )

        inputs.properties(propertyMap)
        filesMatching("fabric.mod.json") {
            expand(propertyMap)
        }
    }

    withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.release.set(libs.versions.jdk.get().toInt())
    }
}

// Optional: ./gradlew :fabric264:runClientGameTest -PwithSodium runs with the jars in fabric264/testmods/
// (Sodium, Iris, whatever else a modpack has - gitignored).
if (project.hasProperty("withSodium")) {
    dependencies {
        runtimeOnly(fileTree("testmods") { include("*.jar") })
    }
}
