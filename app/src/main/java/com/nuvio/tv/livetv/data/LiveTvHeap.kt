package com.nuvio.tv.livetv.data

/** Live TV buffering and Sports refreshes share the same Java heap limit. */
internal fun isSmallLiveTvHeap(maxHeapBytes: Long): Boolean =
    maxHeapBytes in 1L..(384L shl 20)
