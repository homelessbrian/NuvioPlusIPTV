package com.nuvio.tv.livetv.player

/** Only correlate nearby exits. An Android process exit does not identify the cause. */
internal data class Mpeg2History(val pid: Int, val time: Long, val boot: Int) {
    fun matches(exitPid: Int, exitTime: Long): Boolean =
        pid > 0 && pid == exitPid && time > 0 && exitTime - time in 0L..120_000L

    fun bootNote(now: Int): String = when {
        boot < 0 || now < boot -> "boot count unknown"
        now > boot -> "device rebooted since snapshot"
        else -> "same boot"
    }
}

internal fun mpeg2ReportLines(
    values: Map<String, *>,
    session: String,
    priorNote: (Mpeg2History) -> String
): List<String> {
    val current = values["session"] == session
    val key = if (current) "previous" else "last"
    return buildList {
        if (current) values["last"]?.let { add("MPEG-2 current: $it") }
        values[key]?.let {
            val history = Mpeg2History(
                values["${key}Pid"] as? Int ?: -1,
                values["${key}Time"] as? Long ?: 0L,
                values["${key}Boot"] as? Int ?: -1
            )
            add("MPEG-2 prior run: $it · ${priorNote(history)}")
        }
    }
}
