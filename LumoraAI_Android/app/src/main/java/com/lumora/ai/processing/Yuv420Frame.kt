package com.lumora.ai.processing

import android.media.Image

/**
 * Copies YUV_420_888 into tightly packed I420 (Y, U, V) planes.
 * The returned bytes own their memory and remain valid after Image.close().
 */
data class Yuv420Frame(
    val width: Int,
    val height: Int,
    val i420: ByteArray
) {
    companion object {
        fun copyFrom(image: Image): Yuv420Frame {
            require(image.format == android.graphics.ImageFormat.YUV_420_888) {
                "Expected YUV_420_888"
            }
            val width = image.width
            val height = image.height
            val ySize = width * height
            val chromaWidth = (width + 1) / 2
            val chromaHeight = (height + 1) / 2
            val chromaSize = chromaWidth * chromaHeight
            val result = ByteArray(ySize + chromaSize * 2)

            copyPlane(image.planes[0], width, height, result, 0, width)
            copyPlane(image.planes[1], chromaWidth, chromaHeight, result, ySize, chromaWidth)
            copyPlane(image.planes[2], chromaWidth, chromaHeight, result, ySize + chromaSize, chromaWidth)
            return Yuv420Frame(width, height, result)
        }

        private fun copyPlane(
            plane: Image.Plane,
            width: Int,
            height: Int,
            destination: ByteArray,
            destinationOffset: Int,
            destinationStride: Int
        ) {
            val buffer = plane.buffer.duplicate()
            val rowStride = plane.rowStride
            val pixelStride = plane.pixelStride
            val basePosition = buffer.position()

            for (row in 0 until height) {
                val rowStart = basePosition + row * rowStride
                for (column in 0 until width) {
                    val sourceIndex = rowStart + column * pixelStride
                    val targetIndex = destinationOffset + row * destinationStride + column
                    if (sourceIndex < buffer.limit() && targetIndex < destination.size) {
                        destination[targetIndex] = buffer.get(sourceIndex)
                    }
                }
            }
        }
    }
}
