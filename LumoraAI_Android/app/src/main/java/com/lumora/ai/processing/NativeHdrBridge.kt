package com.lumora.ai.processing

/**
 * Experimental temporal I420 averaging. This does not align moving frames
 * and is not an implementation of Google HDR+.
 */
object NativeHdrBridge {
    val isAvailable: Boolean = runCatching {
        System.loadLibrary("lumora_hdr")
        true
    }.getOrDefault(false)

    private external fun nativeAverageI420(
        frames: Array<ByteArray>,
        width: Int,
        height: Int
    ): ByteArray?

    fun average(frames: List<Yuv420Frame>): Yuv420Frame? {
        if (!isAvailable || frames.size !in 2..15) return null
        val first = frames.first()
        if (frames.any { it.width != first.width || it.height != first.height }) return null
        val merged = runCatching {
            nativeAverageI420(
                frames.map { it.i420 }.toTypedArray(),
                first.width,
                first.height
            )
        }.getOrNull() ?: return null
        return if (merged.size == first.i420.size) {
            Yuv420Frame(first.width, first.height, merged)
        } else null
    }
}
