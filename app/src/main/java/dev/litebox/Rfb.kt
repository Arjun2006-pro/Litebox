package dev.litebox

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

interface FrameSink {
    fun resize(w: Int, h: Int)
    fun pixels(x: Int, y: Int, w: Int, h: Int, colors: IntArray)
    fun present()
}

// RFB 3.8. Only Raw is negotiated, so decoding needs a small fixed-size stripe.
class Rfb(input: InputStream, output: OutputStream, private val sink: FrameSink) {
    private val source = DataInputStream(input.buffered(65536))
    private val target = DataOutputStream(output.buffered())
    var width = 0
        private set
    var height = 0
        private set

    fun handshake() {
        val version = ByteArray(12).also { source.readFully(it) }
        require(version.decodeToString() == "RFB 003.008\n") { "Expected RFB 3.8" }
        target.write(version)
        target.flush()
        val types = ByteArray(source.readUnsignedByte()).also { source.readFully(it) }
        require(types.contains(1.toByte())) { "Private display refused connection" }
        target.writeByte(1)
        target.flush()
        check(source.readInt() == 0)
        target.writeByte(1)
        target.flush()
        width = source.readUnsignedShort()
        height = source.readUnsignedShort()
        require(width in 1..1920 && height in 1..1080)
        source.skipExact(16)
        source.skipExact(source.readInt())
        sink.resize(width,height)
        // SetPixelFormat: 16-bit little-endian RGB565. Linux stays at depth 24.
        target.write(byteArrayOf(0,0,0,0, 16,16,0,1, 0,31,0,63,0,31, 11,5,0,0,0,0))
        target.write(byteArrayOf(2,0,0,1,0,0,0,0))
        request(false)
    }

    private fun DataInputStream.skipExact(n: Int) {
        require(n in 0..1048576)
        var left = n
        while (left>0) {
            val amount = skipBytes(left)
            if (amount==0) { readUnsignedByte(); left-- } else left -= amount
        }
    }

    @Synchronized fun request(incremental: Boolean) {
        target.writeByte(3)
        target.writeBoolean(incremental)
        target.writeInt(0)
        target.writeShort(width)
        target.writeShort(height)
        target.flush()
    }

    @Synchronized fun pointer(x: Int, y: Int, mask: Int) {
        target.writeByte(5)
        target.writeByte(mask)
        target.writeShort(x.coerceIn(0,width-1))
        target.writeShort(y.coerceIn(0,height-1))
        target.flush()
    }

    @Synchronized fun key(code: Int, down: Boolean) {
        target.writeByte(4)
        target.writeBoolean(down)
        target.writeShort(0)
        target.writeInt(code)
        target.flush()
    }

    private val colors = IntArray(1920 * 24)
    private val raw = ByteArray(colors.size * 2)

    fun message() {
        when (val type = source.readUnsignedByte()) {
            0 -> {
                source.readUnsignedByte()
                val count = source.readUnsignedShort()
                require(count < 8192)
                repeat(count) {
                    val x=source.readUnsignedShort()
                    val y=source.readUnsignedShort()
                    val w=source.readUnsignedShort()
                    val h=source.readUnsignedShort()
                    require(w>0 && h>0 && x+w<=width && y+h<=height)
                    require(source.readInt()==0) { "Unexpected framebuffer encoding" }
                    var line=0
                    while (line<h) {
                        val rows = minOf(h-line,24)
                        source.readFully(raw,0,w*rows*2)
                        for (i in 0 until w*rows) {
                            val p = (raw[2*i].toInt() and 255) or ((raw[2*i+1].toInt() and 255) shl 8)
                            val r = p shr 11
                            val g = (p shr 5) and 63
                            val b = p and 31
                            colors[i] = (255 shl 24) or ((r*255/31) shl 16) or
                                ((g*255/63) shl 8) or (b*255/31)
                        }
                        sink.pixels(x,y+line,w,rows,colors)
                        line+=rows
                    }
                }
                sink.present()
                request(true)
            }
            2 -> Unit // bell
            3 -> { source.skipExact(3); source.skipExact(source.readInt()) }
            else -> error("Unexpected RFB message $type")
        }
    }
}
