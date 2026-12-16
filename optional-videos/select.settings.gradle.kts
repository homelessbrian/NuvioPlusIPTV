/*
 * Copyright (C) 2026 ghbarker
 * Originally developed for Nuvio + IPTV
 * https://github.com/homelessbrian/NuvioPlusIPTV
 *
 * SPDX-License-Identifier: GPL-3.0-only
 */
// This script is only applied by builds that explicitly request the optional video page.
val checkout = file(providers.gradleProperty("nuvioOneDir").get())
val revision = providers.exec {
    commandLine("git", "-C", checkout.absolutePath, "rev-parse", "HEAD")
}.standardOutput.asText.get().trim()
require(revision == "54951ad0aca957299fea1d38f13b76e08097ff60") {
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
