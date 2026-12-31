/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
// Full TV builds use the same audited source revision. No moving branches and
// no writes to a developer's supplied checkout. Fetch on a cold cache only.
val pin = "54951ad0aca957299fea1d38f13b76e08097ff60"
val supplied = providers.gradleProperty("nuvioOneDir").orNull
val checkout = supplied?.let { file(it) }
    ?: gradle.gradleUserHomeDir.resolve("caches/nuvio-media/$pin")
if (supplied == null && !checkout.resolve("mediaservicecore/LICENSE-MediaServiceCore").isFile) {
    require(!gradle.startParameter.isOffline) {
        "First build requires network access or -PnuvioOneDir=/path/to/Nuvio-One at $pin"
    }
    val parent = checkout.parentFile.apply { mkdirs() }
    val staging = java.nio.file.Files.createTempDirectory(parent.toPath(), "fetch-").toFile()
    try {
        fun git(vararg args: String) {
            providers.exec {
                commandLine(listOf("git", "-C", staging.absolutePath) + args)
            }.result.get().assertNormalExitValue()
        }
        git("init", "--quiet")
        git("sparse-checkout", "set", "mediaservicecore")
        git("remote", "add", "origin", "https://github.com/zoga2o3-ops/Nuvio-One.git")
        git("fetch", "--depth=1", "--no-tags", "--filter=blob:none", "origin", pin)
        git("checkout", "--quiet", "--detach", pin)
        require(staging.renameTo(checkout) || checkout.isDirectory) { "Cannot cache Nuvio One dependencies" }
    } finally {
        if (staging.isDirectory) staging.deleteRecursively()
    }
}
val revision = providers.exec {
    commandLine("git", "-C", checkout.absolutePath, "rev-parse", "HEAD")
}.standardOutput.asText.get().trim()
require(revision == pin) {
    "Unsupported Nuvio One revision. See optional-videos/README.md."
}
val rawSource = checkout.resolve("mediaservicecore")
require(rawSource.resolve("LICENSE-MediaServiceCore").isFile) { "See optional-videos/README.md for the pinned Nuvio One source." }

// Apply audited upstream MediaServiceCore patches onto a separate cached copy so
// neither the raw pin cache nor a developer's -PnuvioOneDir checkout is mutated.
val patchFiles = listOf(
    file("patches/mediaservicecore-potoken-fixes.patch"),
    file("patches/mediaservicecore-visitor-id.patch"),
    file("patches/mediaservicecore-client-order.patch")
)
patchFiles.forEach { patch ->
    require(patch.isFile) { "Missing MediaServiceCore patch: ${patch.path}" }
}
val patchHash = java.security.MessageDigest.getInstance("SHA-256").apply {
    for (patch in patchFiles) {
        update(patch.name.toByteArray(Charsets.UTF_8))
        update(0)
        update(patch.readBytes())
        update(0)
    }
}.digest().take(6).joinToString("") { "%02x".format(it) }
val source = gradle.gradleUserHomeDir.resolve("caches/nuvio-media/$pin-patched-$patchHash")
val patchMarker = source.resolve(".patches-applied")
if (!patchMarker.isFile) {
    val parent = source.parentFile.apply { mkdirs() }
    val staging = java.nio.file.Files.createTempDirectory(parent.toPath(), "patch-").toFile()
    try {
        rawSource.walkTopDown()
            .onEnter { dir -> dir == rawSource || (dir.name != "build" && dir.name != ".gradle" && dir.name != ".git") }
            .forEach { src ->
                val rel = src.relativeTo(rawSource)
                val dst = if (rel.path.isEmpty()) staging else staging.resolve(rel)
                if (src.isDirectory) dst.mkdirs() else src.copyTo(dst, overwrite = true)
            }
        fun git(vararg args: String) {
            providers.exec {
                commandLine(listOf("git", "-C", staging.absolutePath) + args)
            }.result.get().assertNormalExitValue()
        }
        git("init", "--quiet")
        for (patch in patchFiles) {
            // The engine and this patch can be checked out with different line endings (Windows).
            git("apply", "--whitespace=nowarn", "--ignore-whitespace", patch.absolutePath)
        }
        staging.resolve(".git").deleteRecursively()
        staging.resolve(".patches-applied").writeText(patchHash)
        if (source.exists() && !patchMarker.isFile) {
            source.deleteRecursively()
        }
        require(staging.renameTo(source) || patchMarker.isFile) {
            "Cannot stage patched MediaServiceCore cache"
        }
    } finally {
        if (staging.isDirectory) staging.deleteRecursively()
    }
}
include(":mediaservicecore")
project(":mediaservicecore").projectDir = source
for (component in listOf("mediaserviceinterfaces", "youtubeapi", "sharedutils", "commons-io-2.8.0", "j2v8")) {
    val path = ":mediaservicecore:$component"
    include(path)
    project(path).projectDir = source.resolve(component)
}
