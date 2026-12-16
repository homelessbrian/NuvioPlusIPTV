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
val source = checkout.resolve("mediaservicecore")
require(source.resolve("LICENSE-MediaServiceCore").isFile) { "See optional-videos/README.md for the pinned Nuvio One source." }
include(":mediaservicecore")
project(":mediaservicecore").projectDir = source
for (component in listOf("mediaserviceinterfaces", "youtubeapi", "sharedutils", "commons-io-2.8.0", "j2v8")) {
    val path = ":mediaservicecore:$component"
    include(path)
    project(path).projectDir = source.resolve(component)
}
