allprojects {
    repositories {
        google()
        mavenCentral()
    }
}

val newBuildDir: Directory =
    rootProject.layout.buildDirectory
        .dir("../../build")
        .get()
rootProject.layout.buildDirectory.value(newBuildDir)

subprojects {
    val newSubprojectBuildDir: Directory = newBuildDir.dir(project.name)
    project.layout.buildDirectory.value(newSubprojectBuildDir)
}
subprojects {
    project.evaluationDependsOn(":app")
}

// 车机 Android 5.1（API 22）适配：minSdk 在 app/build.gradle.kts 里设为 22，
// 插件库(audio_session/mobile_scanner/shared_preferences)各自声明的 minSdk
// 通过 app/AndroidManifest.xml 的 tools:overrideLibrary 覆盖 —— 不在 Gradle
// 层用 subprojects.afterEvaluate 改，否则 AGP 升级后报「already evaluated」。

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}
