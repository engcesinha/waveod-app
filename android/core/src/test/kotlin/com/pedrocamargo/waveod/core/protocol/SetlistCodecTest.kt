package com.pedrocamargo.waveod.core.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** the records are the ones studio/waveod_studio/setlist.py writes (the vectors come from it) */
class SetlistCodecTest {
    private val setlistHex = "574c01030d43756c746f20446f6d696e676f124772616e646520c3a9206f2053656e686f7209030248001100074f6365616e6f730200000000ffff1758585858585858585858585858585858585858585858580b02032c01ef00"
    private val repHex = "57520103124772616e646520c3a9206f2053656e686f7209030248001100074f6365616e6f730200000000ffff1758585858585858585858585858585858585858585858580b02032c01ef00"
    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private val songs = listOf(
        SetlistCodec.Song("Grande é o Senhor", 9, true, true, 2, 72, 17),
        SetlistCodec.Song("Oceanos", 2, false, false, 0, 0, -1),
        SetlistCodec.Song("X".repeat(40), 11, false, true, 3, 300, 239),
    )

    @Test fun theSetlistIsWrittenAsThePythonStudioWritesIt() {
        assertEquals(setlistHex, hex(SetlistCodec.encodeSetlist(SetlistCodec.Setlist("Culto Domingo", songs))))
    }

    @Test fun theRepertoireIsWrittenAsThePythonStudioWritesIt() {
        assertEquals(repHex, hex(SetlistCodec.encodeRepertoire(songs)))
    }

    @Test fun theRecordsReadBack() {
        val sl = SetlistCodec.decodeSetlist(hex(setlistHex))
        assertEquals("Culto Domingo", sl.name)
        assertEquals(3, sl.songs.size)
        assertEquals("Grande é o Senhor", sl.songs[0].name)
        assertEquals("Am", sl.songs[0].keyName)
        assertTrue(sl.songs[0].pad)
        assertEquals(17, sl.songs[0].preset)
        assertEquals(-1, sl.songs[1].preset)
        assertEquals(23, sl.songs[2].name.length)
        assertEquals(300, sl.songs[2].bpm)
        assertEquals(3, SetlistCodec.decodeRepertoire(hex(repHex)).size)
    }

    @Test(expected = SetlistCodec.SetlistError::class) fun aCutRecordIsRefused() {
        SetlistCodec.decodeSetlist(hex(setlistHex).copyOf(20))
    }
}
