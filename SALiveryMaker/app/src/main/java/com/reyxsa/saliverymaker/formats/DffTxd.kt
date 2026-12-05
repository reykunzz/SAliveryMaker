package com.reyxsa.saliverymaker.formats

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Read-only support for RenderWare DFF (models) and TXD (texture dictionaries)
 * as used by GTA San Andreas PC/Android mods.
 *
 * Scope in V4:
 *  - TXD: list textures, read name/size/format, decode level-0 pixels for
 *    DXT1, DXT3, DXT5, A8R8G8B8, X8R8G8B8 and R8G8B8.
 *  - DFF: list the texture names referenced by materials.
 *
 * Not included yet: writing TXD/DFF, palette textures, mobile-specific
 * compressed formats (ETC/PVRTC/ATC). Those are reported as unsupported.
 */
object DffTxd {

    private const val CHUNK_HEADER = 12
    private const val MAX_DEPTH = 32

    private const val ID_STRING = 0x02
    private const val ID_TEXTURE = 0x06
    private const val ID_TEXTURE_NATIVE = 0x15
    private const val ID_TEXTURE_DICTIONARY = 0x16

    /** Chunks that contain other chunks and may hold material textures. */
    private val containerIds = setOf(
        0x03, // extension
        0x07, // material
        0x08, // material list
        0x0E, // frame list
        0x0F, // geometry
        0x10, // clump
        0x14, // atomic
        0x1A  // geometry list
    )

    private const val FOURCC_DXT1 = 0x31545844
    private const val FOURCC_DXT3 = 0x33545844
    private const val FOURCC_DXT5 = 0x35545844
    private const val D3D_R8G8B8 = 20
    private const val D3D_A8R8G8B8 = 21
    private const val D3D_X8R8G8B8 = 22

    data class TxdTexture(
        val name: String,
        val width: Int,
        val height: Int,
        val format: String,
        val supported: Boolean,
        /** Raw level-0 bytes as stored in the file. Decode with [toPixels]. */
        internal val level0: ByteArray
    )

    // ---------------------------------------------------------------- TXD

    fun parseTxd(bytes: ByteArray): List<TxdTexture> {
        val buf = wrap(bytes)
        val root = chunkAt(buf, 0, bytes.size)
        require(root.type == ID_TEXTURE_DICTIONARY) {
            "Bukan file TXD (chunk ID 0x${root.type.toString(16)})"
        }
        val out = mutableListOf<TxdTexture>()
        forEachChild(buf, root.dataStart, root.end) { child ->
            if (child.type == ID_TEXTURE_NATIVE) out += parseNativeTexture(buf, child)
        }
        return out
    }

    private fun parseNativeTexture(buf: ByteBuffer, chunk: Chunk): TxdTexture {
        var p = chunk.dataStart
        val end = chunk.end
        require(p + 8 + 64 + 4 * 2 + 4 <= end) { "Header texture terpotong" }

        val platform = buf.getInt(p); p += 4
        p += 4 // filter / addressing flags
        val name = readFixedString(buf, p, 32); p += 32
        p += 32 // mask name
        val rasterFormat = buf.getInt(p); p += 4
        val d3dFormat = buf.getInt(p); p += 4
        val width = buf.getShort(p).toInt() and 0xFFFF; p += 2
        val height = buf.getShort(p).toInt() and 0xFFFF; p += 2
        p += 1 // depth
        val levels = buf.get(p).toInt() and 0xFF; p += 1
        p += 1 // raster type
        p += 1 // compression flags
        require(levels >= 1) { "Texture tanpa level mipmap" }
        require(width > 0 && height > 0) { "Ukuran texture $name tidak valid" }

        val dataSize = buf.getInt(p); p += 4
        require(dataSize >= 0 && p + dataSize <= end) { "Data texture $name terpotong" }
        val level0 = bytesAt(buf, p, dataSize)

        val formatName: String
        val supported: Boolean
        when {
            platform != 8 && platform != 9 -> {
                formatName = "platform $platform"; supported = false
            }
            d3dFormat == FOURCC_DXT1 -> { formatName = "DXT1"; supported = true }
            d3dFormat == FOURCC_DXT3 -> { formatName = "DXT3"; supported = true }
            d3dFormat == FOURCC_DXT5 -> { formatName = "DXT5"; supported = true }
            d3dFormat == D3D_A8R8G8B8 || d3dFormat == D3D_X8R8G8B8 -> {
                formatName = "RGBA32"; supported = true
            }
            d3dFormat == D3D_R8G8B8 -> { formatName = "RGB24"; supported = true }
            else -> {
                formatName = "fmt 0x${d3dFormat.toString(16)} / raster 0x${rasterFormat.toString(16)}"
                supported = false
            }
        }
        return TxdTexture(name, width, height, formatName, supported, level0)
    }

    /** Decodes level-0 pixels to ARGB ints (Android ARGB_8888 layout). */
    fun toPixels(tex: TxdTexture): IntArray {
        require(tex.supported) { "Format ${tex.format} belum didukung" }
        val w = tex.width
        val h = tex.height
        val d = tex.level0
        return when (tex.format) {
            "DXT1" -> decodeDxt(d, w, h, 1)
            "DXT3" -> decodeDxt(d, w, h, 3)
            "DXT5" -> decodeDxt(d, w, h, 5)
            "RGBA32" -> IntArray(w * h) { i ->
                val o = i * 4
                require(o + 3 < d.size) { "Data RGBA32 terpotong" }
                (d[o].toInt() and 0xFF) or
                    ((d[o + 1].toInt() and 0xFF) shl 8) or
                    ((d[o + 2].toInt() and 0xFF) shl 16) or
                    ((d[o + 3].toInt() and 0xFF) shl 24)
            }
            "RGB24" -> IntArray(w * h) { i ->
                val o = i * 3
                require(o + 2 < d.size) { "Data RGB24 terpotong" }
                (d[o].toInt() and 0xFF) or
                    ((d[o + 1].toInt() and 0xFF) shl 8) or
                    ((d[o + 2].toInt() and 0xFF) shl 16) or
                    (0xFF shl 24)
            }
            else -> error("Format tidak dikenal")
        }
    }

    // ---------------------------------------------------------------- DFF

    /** Returns the distinct texture names referenced by the DFF's materials. */
    fun parseDffTextureNames(bytes: ByteArray): List<String> {
        val buf = wrap(bytes)
        val names = LinkedHashSet<String>()
        collectTextureNames(buf, 0, bytes.size, names, 0)
        return names.toList()
    }

    private fun collectTextureNames(
        buf: ByteBuffer, start: Int, end: Int, out: MutableSet<String>, depth: Int
    ) {
        require(depth <= MAX_DEPTH) { "Struktur DFF terlalu dalam" }
        forEachChild(buf, start, end) { chunk ->
            when {
                chunk.type == ID_TEXTURE -> {
                    // Texture chunk: Struct, then String (diffuse name), String (mask name), Extension.
                    var name: String? = null
                    forEachChild(buf, chunk.dataStart, chunk.end) { inner ->
                        if (name == null && inner.type == ID_STRING) {
                            name = readCString(buf, inner)
                        }
                    }
                    name?.takeIf { it.isNotBlank() }?.let { out.add(it) }
                }
                chunk.type in containerIds -> {
                    collectTextureNames(buf, chunk.dataStart, chunk.end, out, depth + 1)
                }
            }
        }
    }

    // ---------------------------------------------------------- RW helpers

    private class Chunk(val type: Int, val size: Int, val dataStart: Int) {
        val end: Int get() = dataStart + size
    }

    private fun wrap(bytes: ByteArray): ByteBuffer =
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    private fun chunkAt(buf: ByteBuffer, pos: Int, limit: Int): Chunk {
        require(pos >= 0 && pos + CHUNK_HEADER <= limit) { "Header chunk di luar file" }
        val type = buf.getInt(pos)
        val size = buf.getInt(pos + 4)
        require(size >= 0 && pos + CHUNK_HEADER + size <= limit) {
            "Ukuran chunk tidak valid (0x${type.toString(16)})"
        }
        return Chunk(type, size, pos + CHUNK_HEADER)
    }

    private inline fun forEachChild(buf: ByteBuffer, start: Int, end: Int, action: (Chunk) -> Unit) {
        var pos = start
        while (pos + CHUNK_HEADER <= end) {
            val chunk = chunkAt(buf, pos, end)
            action(chunk)
            pos = chunk.end
        }
    }

    private fun readCString(buf: ByteBuffer, chunk: Chunk): String {
        val bytes = bytesAt(buf, chunk.dataStart, chunk.size)
        return String(bytes, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
    }

    private fun bytesAt(buf: ByteBuffer, pos: Int, len: Int): ByteArray {
        val dup = buf.duplicate()
        dup.position(pos)
        val out = ByteArray(len)
        dup.get(out)
        return out
    }

    private fun readFixedString(buf: ByteBuffer, pos: Int, len: Int): String {
        val bytes = bytesAt(buf, pos, len)
        return String(bytes, Charsets.ISO_8859_1).substringBefore('\u0000').trim()
    }

    // ----------------------------------------------------------- DXT decode

    private fun rgb565ToArgb(c: Int): Int {
        val r = (c shr 11) and 31
        val g = (c shr 5) and 63
        val b = c and 31
        val r8 = (r * 255) / 31
        val g8 = (g * 255) / 63
        val b8 = (b * 255) / 31
        return (0xFF shl 24) or (r8 shl 16) or (g8 shl 8) or b8
    }

    private fun decodeDxt(data: ByteArray, w: Int, h: Int, variant: Int): IntArray {
        val out = IntArray(w * h)
        val blockBytes = if (variant == 1) 8 else 16
        val blocksX = (w + 3) / 4
        val blocksY = (h + 3) / 4
        require(data.size >= blocksX * blocksY * blockBytes) { "Data DXT$variant terpotong" }

        for (by in 0 until blocksY) for (bx in 0 until blocksX) {
            val base = (by * blocksX + bx) * blockBytes
            val colorOff = if (variant == 1) base else base + 8

            val c0 = u16(data, colorOff)
            val c1 = u16(data, colorOff + 2)
            val palette = IntArray(4)
            palette[0] = rgb565ToArgb(c0)
            palette[1] = rgb565ToArgb(c1)
            val c0Rgb = palette[0] and 0xFFFFFF
            val c1Rgb = palette[1] and 0xFFFFFF
            if (variant == 1 && c0 <= c1) {
                palette[2] = blendRgb(c0Rgb, c1Rgb, 1, 1) or (0xFF shl 24)
                palette[3] = 0x00000000
            } else {
                palette[2] = blendRgb(c0Rgb, c1Rgb, 2, 1) or (0xFF shl 24)
                palette[3] = blendRgb(c0Rgb, c1Rgb, 1, 2) or (0xFF shl 24)
            }
            val indices = u32(data, colorOff + 4)

            // Alpha for each of the 16 pixels (0..255)
            val alpha = IntArray(16) { 255 }
            if (variant == 3) {
                for (i in 0 until 16) {
                    // 4 bits per pixel, two pixels per byte, low nibble first
                    val byte = data[base + i / 2].toInt() and 0xFF
                    val nibble = if (i % 2 == 0) byte and 0xF else (byte shr 4) and 0xF
                    alpha[i] = nibble * 17
                }
            } else if (variant == 5) {
                val a0 = data[base].toInt() and 0xFF
                val a1 = data[base + 1].toInt() and 0xFF
                val aTable = IntArray(8)
                aTable[0] = a0; aTable[1] = a1
                if (a0 > a1) {
                    for (k in 1..6) aTable[k + 1] = ((7 - k) * a0 + k * a1) / 7
                } else {
                    for (k in 1..4) aTable[k + 1] = ((5 - k) * a0 + k * a1) / 5
                    aTable[6] = 0; aTable[7] = 255
                }
                var bits = 0L
                for (k in 0 until 6) bits = bits or ((data[base + 2 + k].toLong() and 0xFF) shl (8 * k))
                for (i in 0 until 16) {
                    alpha[i] = aTable[((bits shr (3 * i)) and 7).toInt()]
                }
            }

            for (py in 0 until 4) for (px in 0 until 4) {
                val x = bx * 4 + px
                val y = by * 4 + py
                if (x >= w || y >= h) continue
                val i = py * 4 + px
                val idx = ((indices ushr (2 * i)) and 3).toInt()
                val argb = palette[idx]
                val a = if (variant == 1) (argb ushr 24) and 0xFF else alpha[i]
                out[y * w + x] = (a shl 24) or (argb and 0x00FFFFFF)
            }
        }
        return out
    }

    private fun blendRgb(c0: Int, c1: Int, wa: Int, wb: Int): Int {
        val total = wa + wb
        val r = (((c0 shr 16) and 0xFF) * wa + ((c1 shr 16) and 0xFF) * wb) / total
        val g = (((c0 shr 8) and 0xFF) * wa + ((c1 shr 8) and 0xFF) * wb) / total
        val b = ((c0 and 0xFF) * wa + (c1 and 0xFF) * wb) / total
        return (r shl 16) or (g shl 8) or b
    }

    private fun u16(d: ByteArray, o: Int): Int =
        (d[o].toInt() and 0xFF) or ((d[o + 1].toInt() and 0xFF) shl 8)

    private fun u32(d: ByteArray, o: Int): Long =
        (u16(d, o).toLong()) or (u16(d, o + 2).toLong() shl 16)
}
