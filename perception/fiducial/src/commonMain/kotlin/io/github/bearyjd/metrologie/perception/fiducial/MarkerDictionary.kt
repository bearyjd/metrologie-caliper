package io.github.bearyjd.metrologie.perception.fiducial

/**
 * Own 5x5-bit marker dictionary (7x7 cells with a black one-cell border). NOT AprilTag- or ArUco-compatible: it is
 * generated deterministically in code (greedy search, fixed seed) so the detector can be implemented and tested without
 * a third-party library (design rationale and honest limits: docs/adr/0011). Every pair of codes, and every code against its own non-trivial rotations, differs in at least
 * [MIN_DISTANCE] bits over all four rotations; the decoder accepts at most [MAX_CORRECTION] bit errors.
 * Bit order: row-major, index i*5+j, 1 = white cell. Printing these markers is the job of the board generator (E8-1).
 */
public object MarkerDictionary {
    public const val N: Int = 5
    public const val MIN_DISTANCE: Int = 6
    public const val MAX_CORRECTION: Int = 1
    public const val SIZE: Int = 16
    /** Codes with fewer white cells than this (or fewer black cells than 25 - [MAX_WHITE]) look like a plain dark square or text-free blob and are excluded. */
    public const val MIN_WHITE: Int = 6
    public const val MAX_WHITE: Int = 19
    /** A code whose mirror image is closer than this to another entry is excluded (a reflected sighting must not read as another id). */
    public const val MIN_MIRROR_DISTANCE: Int = 2

    public fun rotateCw(code: Int): Int {
        var out = 0
        for (i in 0 until N) for (j in 0 until N) {
            // new[i][j] = old[N-1-j][i]
            if ((code shr ((N - 1 - j) * N + i)) and 1 == 1) out = out or (1 shl (i * N + j))
        }
        return out
    }

    public fun bit(code: Int, i: Int, j: Int): Int = (code shr (i * N + j)) and 1

    public fun rotations(code: Int): IntArray {
        val r = IntArray(4); r[0] = code
        for (k in 1..3) r[k] = rotateCw(r[k - 1])
        return r
    }

    /** Left-right mirror image of [code]. Combined with the four rotations this covers every reflection. */
    public fun mirror(code: Int): Int {
        var out = 0
        for (i in 0 until N) for (j in 0 until N) if (bit(code, i, N - 1 - j) == 1) out = out or (1 shl (i * N + j))
        return out
    }

    public fun whiteWeight(code: Int): Int = code.countOneBits()

    /** Smallest Hamming distance between any two entries over all four rotations of one of them, and between an entry and its own non-trivial rotations. */
    public fun minDistance(entries: IntArray): Int {
        var m = Int.MAX_VALUE
        for (a in entries.indices) {
            val ra = rotations(entries[a])
            for (k in 1..3) m = minOf(m, (ra[k] xor entries[a]).countOneBits())
            for (b in entries.indices) if (b != a) for (k in 0..3) m = minOf(m, (ra[k] xor entries[b]).countOneBits())
        }
        return m
    }

    /** Smallest distance from the mirror image (any rotation) of one entry to a DIFFERENT entry. */
    public fun minMirrorDistance(entries: IntArray): Int {
        var m = Int.MAX_VALUE
        for (a in entries.indices) {
            val rm = rotations(mirror(entries[a]))
            for (b in entries.indices) if (b != a) for (k in 0..3) m = minOf(m, (rm[k] xor entries[b]).countOneBits())
        }
        return m
    }

    public val codes: IntArray = generate().also {
        check(minDistance(it) >= MIN_DISTANCE) { "dictionary minimum distance below $MIN_DISTANCE" }
        check(minMirrorDistance(it) >= MIN_MIRROR_DISTANCE) { "dictionary mirror distance below $MIN_MIRROR_DISTANCE" }
        check(it.all { c -> whiteWeight(c) in MIN_WHITE..MAX_WHITE })
    }

    /** Matches an observed code (any rotation). Returns (id, cwRotations) or null when no entry is within [MAX_CORRECTION]. */
    public fun match(observed: Int): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var bestD = MAX_CORRECTION + 1
        for (id in codes.indices) {
            val rots = rotations(codes[id])
            for (r in 0..3) {
                val d = (rots[r] xor observed).countOneBits()
                if (d < bestD) { bestD = d; best = id to r }
            }
        }
        return best
    }

    private fun generate(): IntArray {
        var s = 0x2545F491L
        fun next(): Int { s = s * 6364136223846793005L + 1442695040888963407L; return ((s ushr 33) and 0x1FFFFFF).toInt() }
        val out = ArrayList<Int>()
        var guard = 0
        while (out.size < SIZE && guard++ < 5_000_000) {
            val c = next()
            val rc = rotations(c)
            var ok = whiteWeight(c) in MIN_WHITE..MAX_WHITE
            if (!ok) continue
            for (k in 1..3) if ((rc[k] xor c).countOneBits() < MIN_DISTANCE) { ok = false; break }
            if (ok) for (o in out) {
                for (k in 0..3) if ((rc[k] xor o).countOneBits() < MIN_DISTANCE) { ok = false; break }
                if (!ok) break
            }
            if (ok) {
                // Mirror constraint, both directions: the candidate's mirror vs accepted entries and accepted entries' mirrors vs the candidate.
                val rmc = rotations(mirror(c))
                for (o in out) {
                    val rmo = rotations(mirror(o))
                    for (k in 0..3) {
                        if ((rmc[k] xor o).countOneBits() < MIN_MIRROR_DISTANCE || (rmo[k] xor c).countOneBits() < MIN_MIRROR_DISTANCE) ok = false
                    }
                }
            }
            if (ok) out.add(c)
        }
        check(out.size == SIZE) { "dictionary generation failed" }
        return out.toIntArray()
    }
}
