package dev.litebox

import java.io.*
import org.junit.Test
import org.junit.Assert.*

class RfbTest : FrameSink {
    private var pixels=emptyList<Int>()
    private var painted=0
    override fun resize(w: Int,h: Int) { assertEquals(2,w); assertEquals(1,h) }
    override fun present() { painted++ }
    override fun pixels(x: Int,y: Int,w: Int,h: Int,colors: IntArray) { pixels=colors.take(w*h) }
    private val sent=ByteArrayOutputStream()
    private fun session(width: Int=2): Rfb {
        val raw=ByteArrayOutputStream()
        DataOutputStream(raw).apply {
            writeBytes("RFB 003.008\n"); writeByte(1); writeByte(1); writeInt(0)
            writeShort(2); writeShort(1); write(ByteArray(16)); writeInt(1); writeByte(65)
            writeShort(0); writeShort(1); writeInt(0); writeShort(width); writeShort(1)
            writeInt(0); write(byteArrayOf(0,-8,-32,7))
        }
        return Rfb(raw.toByteArray().inputStream(),sent,this).apply { handshake() }
    }
    @Test fun decodesLittleEndianAndSendsBoundedEvents() {
        val client=session()
        client.message()
        assertEquals(listOf(0xffff0000.toInt(),0xff00ff00.toInt()),pixels)
        assertEquals(1,painted)
        sent.reset()
        client.pointer(400,-1,1); client.key(0xff0d,true)
        assertArrayEquals(byteArrayOf(5,1,0,1,0,0,4,1,0,0,0,0,-1,13),sent.toByteArray())
    }
    @Test(expected=IllegalArgumentException::class) fun rejectsOutOfBoundsFrame() { session(3).message() }
    @Test fun rejectsUnsafeArchivePaths() {
        for (path in listOf("x//etc","f/../../test","l/./bad","f/a/../b","f/"))
            assertTrue(runCatching { entryName(path) }.isFailure)
        assertEquals("usr/bin/Xvnc",entryName("x/usr/bin/Xvnc"))
    }
}
