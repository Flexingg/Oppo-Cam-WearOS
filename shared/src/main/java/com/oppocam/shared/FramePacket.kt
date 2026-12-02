package com.oppocam.shared

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Simple length-prefixed framing for streaming JPEG viewfinder frames over
 * Wearable Data Layer ChannelClient streams.
 */
object FramePacket {
    private const val MAX_FRAME_BYTES = 512 * 1024 // 512 KB safety cap per frame

    @Throws(IOException::class)
    fun writeFrame(outputStream: OutputStream, jpegBytes: ByteArray) {
        if (jpegBytes.isEmpty() || jpegBytes.size > MAX_FRAME_BYTES) return
        val dos = DataOutputStream(outputStream)
        dos.writeInt(jpegBytes.size)
        dos.write(jpegBytes)
        dos.flush()
    }

    /**
     * Reads the next JPEG frame from [inputStream]. Returns null on clean EOF.
     */
    @Throws(IOException::class)
    fun readFrame(inputStream: InputStream): ByteArray? {
        val dis = DataInputStream(inputStream)
        val length = try {
            dis.readInt()
        } catch (_: EOFException) {
            return null
        }
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw IOException("Invalid frame length: $length")
        }
        val buffer = ByteArray(length)
        dis.readFully(buffer)
        return buffer
    }
}
