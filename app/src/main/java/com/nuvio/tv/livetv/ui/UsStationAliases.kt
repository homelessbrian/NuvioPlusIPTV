package com.nuvio.tv.livetv.ui

// Providers label the same US affiliate with the city, virtual number and call sign in different
// orders. Match the primary service only when the label identifies the affiliate explicitly.
private const val networks = "abc|cbs|nbc|fox|cw|pbs|univision|telemundo"
private val localGroup = Regex("""^(?:\|na\|\s*)?(?:[^\p{L}\p{N}]+\s*)?(?:usa\s+|local\s*-\s*)?(?:$networks)(?:$|\s+(?:network|hd|raw)\b)""")
private val networkName = Regex("""\b($networks)(?=\s|[0-9(]|$)""")
private val bracketCall = Regex("""[\[(]([kw][a-z]{3})(?:-(?:dt|tv|ld|cd))?[\])]""")
private val marketFirst = Regex(""",\s*[a-z]{2}\s+([kw][a-z]{3})\s+(?:$networks)\s+\d{1,3}\b""")
private val networkNumberCall = Regex("""^(?:$networks)\s+\d{1,3}\s+([kw][a-z]{3})\s+\(([a-z]+(?:\s+[a-z]+)+)\)""")
private val timeSuffix = Regex("""\b(?:east|west|pacific|mountain|central)(?:\s+(?:hd|fhd|uhd|sd|raw|4k|\d{2,3}fps))*\s*$""")
private val guideCall = Regex("""^(?:(?:$networks)\d*)?([kw][a-z]{3})(?:-(?:dt|tv|ld|cd))?\.us(?:\d+|_locals\d+)?$""")
private val localGuideCall = Regex("""^(?:loc\.)+(?:$networks)\s+\(([kw][a-z]{3})\)""")
private val feedVariant = Regex("""\b(?:alt(?:ernate)?|plus|weather|news|radio|spanish|espanol|deportes|delayed|timeshift|subchannel|multicast|simulcast|dt[2-9])\b|\b\d{1,3}[.-]\d{1,2}\b|\+""")
private val remainingNote = Regex("""[\[(]([^\])]+)[\])]""")
// Source markers found on labelled local affiliate feeds, distinct from (E) and (W) time feeds.
private val sourceLetter = Regex("""[adfhps]""")
private val primaryServiceNote = Regex("""(?:hd|fhd|uhd|sd|raw|4k|bkp|bk|backup)""")
private val guideSubchannel = Regex("""[kw][a-z]{3}(?:[-.]?(?:dt|tv|ld|cd)[2-9]|[-.][2-9])\.us(?:\d+|_locals\d+)?$""")
private val sportsNetMarket = Regex("""^(?:at\s*&\s*t\s+)?sports\s*net\s+\[([a-z]+(?:\s+[a-z]+)*)](?=\s|$)""")
private val formerSportsNet = Regex("""^at\s*&\s*t\s+sports\s*net(?=\s)""")
private val usNetworkNote = Regex("""^(nhl network|nfl network)\s+\(us\)(?=\s|$)""")
private val repeatedNflRedZone = Regex("""^nfl\s*-\s*(?=nfl\s+red\s*zone\b)""")

private val nhlPackage = Regex("""^(?:nhl package|(?:\|na\|\s*)?usa nhl)$""")
private val labelledNhlTeam = Regex("""^nhl\s+team\s*\|\s*([a-z]+(?:\s+[a-z]+){1,4})$""")

internal fun isUsAffiliateGroup(group: String): Boolean = localGroup.containsMatchIn(group)

internal fun isUsNhlPackage(group: String): Boolean = nhlPackage.matches(group)

internal fun normalizeNhlTeam(label: String): String = labelledNhlTeam.replace(label, "nhl $1")

internal fun usAffiliateIdentity(label: String, guideId: String, affiliateGroup: Boolean): String? {
    if ('(' !in label && '[' !in label && (!affiliateGroup || ',' !in label)) return null
    val network = (if (affiliateGroup) networkName.find(label) else networkName.matchAt(label, 0))
        ?.groupValues?.get(1) ?: return null
    val explicitCall = bracketCall.find(label)
    val numberedCall = if (affiliateGroup && explicitCall == null) networkNumberCall.find(label) else null
    val call = explicitCall?.groupValues?.get(1) ?: numberedCall?.groupValues?.get(1)
        ?: (if (affiliateGroup) marketFirst.find(label)?.groupValues?.get(1) else null)
        ?: return null
    val idCall = guideCall.matchEntire(guideId)?.groupValues?.get(1)
        ?: localGuideCall.find(guideId)?.groupValues?.get(1)
    if ((idCall != null && idCall != call) || guideSubchannel.containsMatchIn(guideId)) return null
    if (feedVariant.containsMatchIn(label) || timeSuffix.containsMatchIn(label)) return null
    val marker = explicitCall ?: numberedCall
    val rest = if (marker == null) label else label.removeRange(marker.range)
    if (remainingNote.findAll(rest).any { note ->
            val value = note.groupValues[1].trim()
            !primaryServiceNote.matches(value) && (!affiliateGroup || !sourceLetter.matches(value))
        }
    ) return null
    return "us-affiliate:$network:$call"
}

/** Retain the market and service variant when a provider uses an older regional sports brand. */
internal fun normalizeUsStationLabel(label: String): String = when {
    label.startsWith("sports") || label.startsWith("at") -> {
        val market = if ('[' in label) sportsNetMarket.find(label) else null
        if (market == null) formerSportsNet.replaceFirst(label, "sportsnet")
        else "sportsnet " + market.groupValues[1] + label.substring(market.range.last + 1)
    }
    label.startsWith("nhl network") || label.startsWith("nfl network") -> usNetworkNote.replaceFirst(label, "$1")
    label.startsWith("nfl ") -> repeatedNflRedZone.replaceFirst(label, "")
    else -> label
}
