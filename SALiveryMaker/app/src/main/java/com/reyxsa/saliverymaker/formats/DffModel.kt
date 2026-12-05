package com.reyxsa.saliverymaker.formats

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * A batch of triangles that share one material (texture or flat color).
 *
 * [vertexData] is interleaved, 8 floats per vertex, 3 vertices per triangle:
 *   x, y, z,  nx, ny, nz,  u, v   (world space, after frame transforms)
 */
class DffGroup(
    val textureName: String?,
    val color: Int,
    val vertexData: FloatArray,
    val vertexCount: Int
)

class DffModel(
    val groups: List<DffGroup>,
    val centerX: Float,
    val centerY: Float,
    val centerZ: Float,
    val radius: Float,
    /** Distinct texture names referenced by the model's materials. */
    val textureNames: List<String>
)

/**
 * Parses a RenderWare clump (.dff) into triangle groups.
 * Supports the geometry layout used by GTA SA (library 0x1803FFFF): one morph target,
 * positions, optional normals, texture coordinate sets, and triangle lists.
 */
object DffModelParser {

    private const val WHITE = -0x1
    private const val MAX_ITEMS = 1_000_000

    private class Chunk(val type: Int, val size: Int, val dataStart: Int) {
        val end: Int get() = dataStart + size
    }

    private class Frame(val rot: FloatArray, val pos: FloatArray, val parent: Int)

    private class MatInfo(val textureName: String?, val color: Int)

    /** tris holds 4 ints per triangle: v1, v2, v3, materialIndex. */
    private class GeomData(
        val nvert: Int,
        val ntri: Int,
        val pos: FloatArray,
        val nrm: FloatArray?,
        val uv: FloatArray?,
        val tris: IntArray,
        val mats: Array<MatInfo>
    )

    fun parse(bytes: ByteArray): DffModel {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val clump = chunkAt(buf, 0, bytes.size)
        require(clump.type == 0x10) { "Bukan model DFF (clump tidak ditemukan)" }

        val frameList = findChild(buf, clump.dataStart, clump.end, 0x0E)
            ?: error("FrameList tidak ada")
        val frames = readFrames(buf, frameList)
        val affines = worldAffines(frames)

        val geomList = findChild(buf, clump.dataStart, clump.end, 0x1A)
            ?: error("GeometryList tidak ada")
        val geomChunks = ArrayList<Chunk>()
        forEachChild(buf, geomList.dataStart, geomList.end) { if (it.type == 0x0F) geomChunks.add(it) }
        require(geomChunks.isNotEmpty()) { "Model tidak punya geometry" }
        val geoms = geomChunks.map { readGeometry(buf, it) }

        // Instances: which geometry is placed by which frame (atomics).
        val instances = ArrayList<Pair<Int, Int>>()
        forEachChild(buf, clump.dataStart, clump.end) { c ->
            if (c.type == 0x14) {
                val st = findChild(buf, c.dataStart, c.end, 0x01)
                if (st != null) {
                    val frame = buf.getInt(st.dataStart)
                    val gi = buf.getInt(st.dataStart + 4)
                    if (frame in frames.indices && gi in geoms.indices) instances.add(frame to gi)
                }
            }
        }
        if (instances.isEmpty()) geoms.indices.forEach { instances.add(0 to it) }

        // Group triangles by material. Pass 1 counts, pass 2 fills.
        val keyToGroup = HashMap<String, Int>()
        val groupTex = ArrayList<String?>()
        val groupColor = ArrayList<Int>()
        val groupCount = ArrayList<Int>()

        fun groupFor(mat: MatInfo): Int {
            val key = mat.textureName?.let { "t:" + it.lowercase() } ?: ("c:" + mat.color)
            return keyToGroup.getOrPut(key) {
                groupTex.add(mat.textureName)
                groupColor.add(mat.color)
                groupCount.add(0)
                groupTex.size - 1
            }
        }

        var totalTris = 0L
        for ((_, gi) in instances) {
            val g = geoms[gi]
            for (t in 0 until g.ntri) {
                val mat = g.mats.getOrNull(g.tris[t * 4 + 3]) ?: MatInfo(null, WHITE)
                val idx = groupFor(mat)
                groupCount[idx] = groupCount[idx] + 1
                totalTris++
            }
        }
        require(totalTris > 0) { "Model tidak punya triangle" }

        val datas = groupCount.map { FloatArray(it * 3 * 8) }
        val cursor = IntArray(groupCount.size)

        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE

        for ((f, gi) in instances) {
            val g = geoms[gi]
            val a = affines[f]
            for (t in 0 until g.ntri) {
                val matIdx = g.tris[t * 4 + 3]
                val mat = g.mats.getOrNull(matIdx) ?: MatInfo(null, WHITE)
                val gidx = groupFor(mat)
                val out = datas[gidx]
                var o = cursor[gidx]

                val i0 = g.tris[t * 4]; val i1 = g.tris[t * 4 + 1]; val i2 = g.tris[t * 4 + 2]
                // Face normal in local space, used when the geometry has no vertex normals.
                val fn = faceNormal(g.pos, i0, i1, i2)

                for (vi in intArrayOf(i0, i1, i2)) {
                    val lx = g.pos[vi * 3]; val ly = g.pos[vi * 3 + 1]; val lz = g.pos[vi * 3 + 2]
                    val wx = a[0] * lx + a[1] * ly + a[2] * lz + a[9]
                    val wy = a[3] * lx + a[4] * ly + a[5] * lz + a[10]
                    val wz = a[6] * lx + a[7] * ly + a[8] * lz + a[11]

                    val nlx: Float; val nly: Float; val nlz: Float
                    if (g.nrm != null) {
                        nlx = g.nrm[vi * 3]; nly = g.nrm[vi * 3 + 1]; nlz = g.nrm[vi * 3 + 2]
                    } else {
                        nlx = fn[0]; nly = fn[1]; nlz = fn[2]
                    }
                    val nx = a[0] * nlx + a[1] * nly + a[2] * nlz
                    val ny = a[3] * nlx + a[4] * nly + a[5] * nlz
                    val nz = a[6] * nlx + a[7] * nly + a[8] * nlz

                    val u = g.uv?.get(vi * 2) ?: 0f
                    val v = g.uv?.get(vi * 2 + 1) ?: 0f

                    out[o] = wx; out[o + 1] = wy; out[o + 2] = wz
                    out[o + 3] = nx; out[o + 4] = ny; out[o + 5] = nz
                    out[o + 6] = u; out[o + 7] = v
                    o += 8

                    if (wx < minX) minX = wx; if (wx > maxX) maxX = wx
                    if (wy < minY) minY = wy; if (wy > maxY) maxY = wy
                    if (wz < minZ) minZ = wz; if (wz > maxZ) maxZ = wz
                }
                cursor[gidx] = o
            }
        }

        val groups = groupCount.indices.map { i ->
            DffGroup(groupTex[i], groupColor[i], datas[i], groupCount[i] * 3)
        }.filter { it.vertexCount > 0 }

        val cx = (minX + maxX) / 2f
        val cy = (minY + maxY) / 2f
        val cz = (minZ + maxZ) / 2f
        val dx = maxX - minX; val dy = maxY - minY; val dz = maxZ - minZ
        val radius = (0.5f * sqrt(dx * dx + dy * dy + dz * dz)).coerceAtLeast(1e-3f)

        val names = groups.mapNotNull { it.textureName }.distinct()
        return DffModel(groups, cx, cy, cz, radius, names)
    }

    // ------------------------------------------------------------ geometry

    private fun readGeometry(buf: ByteBuffer, g: Chunk): GeomData {
        val st = findChild(buf, g.dataStart, g.end, 0x01) ?: error("Struct geometry tidak ada")
        var p = st.dataStart
        val fmt = buf.getInt(p)
        val ntri = buf.getInt(p + 4)
        val nvert = buf.getInt(p + 8)
        val nmorph = buf.getInt(p + 12)
        p += 16
        require(ntri in 0..MAX_ITEMS && nvert in 0..MAX_ITEMS) { "Header geometry tidak valid" }
        require(nmorph >= 1) { "Geometry tanpa morph target" }

        if ((fmt and 0x08) != 0) p += nvert * 4          // prelit colors (skipped)

        val nset = (fmt shr 16) and 0xFF
        var uv: FloatArray? = null
        for (s in 0 until nset) {
            if (s == 0) uv = FloatArray(nvert * 2) { buf.getFloat(p + it * 4) }
            p += nvert * 8
        }

        val tris = IntArray(ntri * 4)
        for (t in 0 until ntri) {
            val q = p + t * 8
            tris[t * 4] = buf.getShort(q).toInt() and 0xFFFF          // v1
            tris[t * 4 + 1] = buf.getShort(q + 2).toInt() and 0xFFFF  // v2
            tris[t * 4 + 3] = buf.getShort(q + 4).toInt() and 0xFFFF  // material
            tris[t * 4 + 2] = buf.getShort(q + 6).toInt() and 0xFFFF  // v3
        }
        p += ntri * 8

        p += 16                                                       // bounding sphere
        val hasPos = buf.getInt(p)
        val hasNrm = buf.getInt(p + 4)
        p += 8
        require(hasPos != 0) { "Geometry tanpa posisi vertex" }

        val pos = FloatArray(nvert * 3) { buf.getFloat(p + it * 4) }
        p += nvert * 12
        var nrm: FloatArray? = null
        if (hasNrm != 0) {
            nrm = FloatArray(nvert * 3) { buf.getFloat(p + it * 4) }
        }

        // Validate vertex indices (not material indices) so a broken file fails here.
        for (t in 0 until ntri) {
            for (k in 0..2) require(tris[t * 4 + k] < nvert) { "Index vertex di luar batas" }
        }

        return GeomData(nvert, ntri, pos, nrm, uv, tris, readMaterials(buf, g))
    }

    private fun readMaterials(buf: ByteBuffer, g: Chunk): Array<MatInfo> {
        val ml = findChild(buf, g.dataStart, g.end, 0x08) ?: return emptyArray()
        val list = ArrayList<MatInfo>()
        forEachChild(buf, ml.dataStart, ml.end) { c ->
            if (c.type == 0x07) list.add(readMaterial(buf, c))
        }
        return list.toTypedArray()
    }

    private fun readMaterial(buf: ByteBuffer, m: Chunk): MatInfo {
        var color = WHITE
        val st = findChild(buf, m.dataStart, m.end, 0x01)
        if (st != null && st.size >= 8) {
            val c = buf.getInt(st.dataStart + 4)     // stored as R, G, B, A bytes
            val r = c and 0xFF
            val gr = (c shr 8) and 0xFF
            val b = (c shr 16) and 0xFF
            color = (0xFF shl 24) or (r shl 16) or (gr shl 8) or b
        }
        var name: String? = null
        val tex = findChild(buf, m.dataStart, m.end, 0x06)
        if (tex != null) {
            val s = findChild(buf, tex.dataStart, tex.end, 0x02)
            if (s != null) name = readCString(buf, s).takeIf { it.isNotBlank() }
        }
        return MatInfo(name, color)
    }

    // ------------------------------------------------------------- frames

    private fun readFrames(buf: ByteBuffer, fl: Chunk): Array<Frame> {
        val st = findChild(buf, fl.dataStart, fl.end, 0x01) ?: error("Struct frame list tidak ada")
        val n = buf.getInt(st.dataStart)
        require(n in 0..MAX_ITEMS) { "Jumlah frame tidak valid" }
        return Array(n) { i ->
            val p = st.dataStart + 4 + i * 56
            Frame(
                FloatArray(9) { buf.getFloat(p + it * 4) },
                FloatArray(3) { buf.getFloat(p + 36 + it * 4) },
                buf.getInt(p + 48)
            )
        }
    }

    /**
     * Each frame becomes a 12-float affine map to model space:
     * indices 0..8 are the 3x3 matrix (row-major), 9..11 the translation.
     * RenderWare stores rotations row-vector style (p' = p*R + t), so the
     * column-form matrix is the transpose of the stored rotation.
     */
    private fun worldAffines(frames: Array<Frame>): Array<FloatArray> {
        val memo = arrayOfNulls<FloatArray>(frames.size)
        fun get(i: Int, depth: Int): FloatArray {
            memo[i]?.let { return it }
            require(depth < 64) { "Hierarki frame terlalu dalam" }
            val f = frames[i]
            val parentA = if (f.parent in frames.indices) get(f.parent, depth + 1) else IDENTITY12
            val a = FloatArray(12)
            for (r in 0..2) for (c in 0..2) {
                var s = 0f
                for (k in 0..2) s += parentA[r * 3 + k] * f.rot[c * 3 + k]
                a[r * 3 + c] = s
            }
            for (r in 0..2) {
                var s = parentA[9 + r]
                for (k in 0..2) s += parentA[r * 3 + k] * f.pos[k]
                a[9 + r] = s
            }
            memo[i] = a
            return a
        }
        return Array(frames.size) { get(it, 0) }
    }

    private val IDENTITY12 = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f)

    private fun faceNormal(pos: FloatArray, i0: Int, i1: Int, i2: Int): FloatArray {
        val ax = pos[i1 * 3] - pos[i0 * 3]; val ay = pos[i1 * 3 + 1] - pos[i0 * 3 + 1]; val az = pos[i1 * 3 + 2] - pos[i0 * 3 + 2]
        val bx = pos[i2 * 3] - pos[i0 * 3]; val by = pos[i2 * 3 + 1] - pos[i0 * 3 + 1]; val bz = pos[i2 * 3 + 2] - pos[i0 * 3 + 2]
        val nx = ay * bz - az * by
        val ny = az * bx - ax * bz
        val nz = ax * by - ay * bx
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        return if (len > 1e-12f) floatArrayOf(nx / len, ny / len, nz / len) else floatArrayOf(0f, 1f, 0f)
    }

    // ------------------------------------------------------ RW chunk helpers

    private fun chunkAt(buf: ByteBuffer, pos: Int, limit: Int): Chunk {
        require(pos >= 0 && pos + 12 <= limit) { "Header chunk di luar file" }
        val type = buf.getInt(pos)
        val size = buf.getInt(pos + 4)
        require(size >= 0 && pos + 12 + size <= limit) {
            "Ukuran chunk tidak valid (0x${type.toString(16)})"
        }
        return Chunk(type, size, pos + 12)
    }

    private inline fun forEachChild(buf: ByteBuffer, start: Int, end: Int, action: (Chunk) -> Unit) {
        var p = start
        while (p + 12 <= end) {
            val c = chunkAt(buf, p, end)
            action(c)
            p = c.end
        }
    }

    private fun findChild(buf: ByteBuffer, start: Int, end: Int, type: Int): Chunk? {
        var found: Chunk? = null
        forEachChild(buf, start, end) { if (found == null && it.type == type) found = it }
        return found
    }

    private fun readCString(buf: ByteBuffer, c: Chunk): String {
        val sb = StringBuilder()
        for (i in 0 until c.size) {
            val b = buf.get(c.dataStart + i).toInt() and 0xFF
            if (b == 0) break
            sb.append(b.toChar())
        }
        return sb.toString().trim()
    }
}
