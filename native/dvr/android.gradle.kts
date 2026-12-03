// Build the isolated Comskip executable against the FFmpeg already packaged by the player.
val mpv = configurations.detachedConfiguration(dependencies.create(
    "io.github.abdallahmehiz:mpv-android-lib-android:${extra["dvrMpvVersion"]}@aar"
)).apply { isTransitive = false }
val extracted = layout.buildDirectory.dir("dvr/mpv")
val extractMpv = tasks.register<Sync>("extractDvrFfmpeg") {
    from({ zipTree(mpv.singleFile) }) { include("jni/**") }
    into(extracted)
}
val sdk = File(extra["dvrSdk"] as String)
val toolchain = File(sdk, "ndk/${extra["dvrNdk"]}/build/cmake/android.toolchain.cmake")
val bin = File(sdk, "cmake/3.22.1/bin")
val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
val source = rootProject.file("native/dvr")
val builds = listOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86").map { abi ->
    tasks.register("buildRecordingComskip${abi.replace("-", "_")}") {
        dependsOn(extractMpv)
        val build = layout.buildDirectory.dir("dvr/build/$abi")
        val output = layout.buildDirectory.file("generated/dvr/jniLibs/$abi/libnuvio_comskip.so")
        inputs.files(fileTree(source) { include("CMakeLists.txt", "*.cpp", "sources/*.tgz") })
        inputs.dir(rootProject.file("app/src/main/cpp/seekthumb/ffmpeg"))
        inputs.dir(extracted.map { it.dir("jni/$abi") })
        inputs.file(toolchain)
        outputs.file(output)
        doLast {
            val cmake = File(bin, "cmake$suffix")
            project.exec {
                commandLine(cmake, "-S", source, "-B", build.get().asFile, "-G", "Ninja",
                    "-DCMAKE_MAKE_PROGRAM=${File(bin, "ninja$suffix")}", "-DCMAKE_TOOLCHAIN_FILE=$toolchain",
                    "-DANDROID_ABI=$abi", "-DANDROID_PLATFORM=android-24", "-DANDROID_STL=c++_static",
                    "-DCMAKE_BUILD_TYPE=Release", "-DMPV_LIBS=${extracted.get().dir("jni").asFile}")
            }
            project.exec { commandLine(cmake, "--build", build.get().asFile, "--target", "dvr", "-j", "2") }
            val destination = output.get().asFile
            destination.parentFile.mkdirs()
            File(build.get().asFile, destination.name).copyTo(destination, overwrite = true)
        }
    }
}
tasks.named("preBuild") { dependsOn(builds) }
