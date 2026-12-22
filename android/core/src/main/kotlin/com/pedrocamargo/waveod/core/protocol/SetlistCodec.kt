package com.pedrocamargo.waveod.core.protocol

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * waveod's setlists and repertoire records (studio/waveod_studio/setlist.py, src/model/setlist.h):
 *   setlist:    "WL" u8 version, u8 count, u8 name length, name, the songs
 *   repertoire: "WR" u8 version, u8 count, the songs
 *   song:       u8 name length, name, u8 key, u8 flags, u8 scene, u16 bpm, i16 preset (little-endian)
 */
object SetlistCodec {
    const val VERSION = 1
    const val SETLISTS = 8
    const val SETLIST_SONGS = 40
    const val REP_SONGS = 100
    const val NAME_LEN = 23
    const val MINOR = 0x01
    const val PAD = 0x02
    const val KEY_REPERTOIRE = 8
    const val KEY_CURRENT = 9
    val KEYS = listOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")

    class SetlistError(message: String) : Exception(message)

    data class Song(
        val name: String = "", val key: Int = 0, val minor: Boolean = false, val pad: Boolean = false,
        val scene: Int = 0, val bpm: Int = 0, val preset: Int = -1, val flags: Int = 0,
    ) {
        /** the same song with every field in the range the pedal accepts */
        fun clean(): Song {
            val f = (flags and (MINOR or PAD).inv()) or (if (minor) MINOR else 0) or (if (pad) PAD else 0)
            return Song(cut(name), Math.floorMod(key, 12), f and MINOR != 0, f and PAD != 0, scene and 3,
                if (bpm in 40..300) bpm else 0, if (preset in 0 until 240) preset else -1, f)
        }
        val keyName get() = KEYS[Math.floorMod(key, 12)] + if (minor) "m" else ""
    }

    data class Setlist(val name: String, val songs: List<Song>)

    /** at most NAME_LEN bytes of UTF-8, not cutting a character */
    fun cut(text: String, n: Int = NAME_LEN): String {
        var b = text.trim().toByteArray(Charsets.UTF_8)
        if (b.size <= n) return String(b, Charsets.UTF_8)
        b = b.copyOf(n)
        while (b.isNotEmpty()) {
            val s = String(b, Charsets.UTF_8)
            if (!s.contains('\uFFFD')) return s
            b = b.copyOf(b.size - 1)
        }
        return ""
    }

    private fun songBytes(s0: Song): ByteArray {
        val s = s0.clean()
        val nb = s.name.toByteArray(Charsets.UTF_8)
        val b = ByteBuffer.allocate(1 + nb.size + 7).order(ByteOrder.LITTLE_ENDIAN)
        b.put(nb.size.toByte()).put(nb).put(s.key.toByte()).put(s.flags.toByte()).put(s.scene.toByte())
            .putShort(s.bpm.toShort()).putShort(s.preset.toShort())
        return b.array()
    }

    private fun readSong(d: ByteArray, at0: Int): Pair<Song, Int> {
        var at = at0
        if (at >= d.size) throw SetlistError("a song is cut short")
        val n = d[at].toInt() and 0xFF
        if (n > NAME_LEN || at + 1 + n + 7 > d.size) throw SetlistError("a song is cut short")
        val name = String(d, at + 1, n, Charsets.UTF_8)
        at += 1 + n
        val b = ByteBuffer.wrap(d, at, 7).order(ByteOrder.LITTLE_ENDIAN)
        val key = b.get().toInt() and 0xFF
        val flags = b.get().toInt() and 0xFF
        val scene = b.get().toInt() and 0xFF
        val bpm = b.getShort().toInt() and 0xFFFF
        val preset = b.getShort().toInt()
        return Song(name, key, flags and MINOR != 0, flags and PAD != 0, scene, bpm, preset, flags).clean() to at + 7
    }

    fun encodeSetlist(sl: Setlist): ByteArray {
        if (sl.songs.size > SETLIST_SONGS) throw SetlistError("a setlist holds $SETLIST_SONGS songs at most")
        val nb = cut(sl.name).toByteArray(Charsets.UTF_8)
        val head = byteArrayOf('W'.code.toByte(), 'L'.code.toByte(), VERSION.toByte(), sl.songs.size.toByte(),
            nb.size.toByte())
        return sl.songs.fold(head + nb) { acc, s -> acc + songBytes(s) }
    }

    fun decodeSetlist(d: ByteArray): Setlist {
        if (d.size < 5 || d[0] != 'W'.code.toByte() || d[1] != 'L'.code.toByte() || d[2].toInt() != VERSION ||
            (d[3].toInt() and 0xFF) > SETLIST_SONGS || (d[4].toInt() and 0xFF) > NAME_LEN) {
            throw SetlistError("not a setlist")
        }
        val nn = d[4].toInt() and 0xFF
        val name = String(d, 5, nn, Charsets.UTF_8)
        var at = 5 + nn
        val songs = ArrayList<Song>()
        repeat(d[3].toInt() and 0xFF) {
            val (s, next) = readSong(d, at)
            songs += s
            at = next
        }
        return Setlist(name, songs)
    }

    fun encodeRepertoire(songs: List<Song>): ByteArray {
        if (songs.size > REP_SONGS) throw SetlistError("the repertoire holds $REP_SONGS songs at most")
        val head = byteArrayOf('W'.code.toByte(), 'R'.code.toByte(), VERSION.toByte(), songs.size.toByte())
        return songs.fold(head) { acc, s -> acc + songBytes(s) }
    }

    fun decodeRepertoire(d: ByteArray): List<Song> {
        if (d.size < 4 || d[0] != 'W'.code.toByte() || d[1] != 'R'.code.toByte() || d[2].toInt() != VERSION ||
            (d[3].toInt() and 0xFF) > REP_SONGS) {
            throw SetlistError("not a repertoire")
        }
        var at = 4
        val songs = ArrayList<Song>()
        repeat(d[3].toInt() and 0xFF) {
            val (s, next) = readSong(d, at)
            songs += s
            at = next
        }
        return songs
    }
}
