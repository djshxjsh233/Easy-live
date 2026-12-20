package com.muse.purelive.site

import java.security.SecureRandom

/**
 * Kotlin port of pure_live's Douyin `a_bogus` generator. Kept in one file:
 * the algorithm only needs SM3, RC4 and two custom base64 alphabets.
 */
@OptIn(ExperimentalUnsignedTypes::class)
internal object DouyinAbogus {
    private const val SALT = "cus"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36"
    private val UA_KEY = byteArrayOf(0, 1, 14)
    private const val ALPHABET_0 = "Dkdpgh2ZmsQB80/MfvV36XI1R45-WUAlEixNLwoqYTOPuzKFjJnry79HbGcaStCe"
    private const val ALPHABET_1 = "ckdp1h4ZKsUB80/Mfvw36XIgR25+WQAlEi7NLboqYTOPuzmFjJnryx9HVGDaStCe"
    private val random = SecureRandom()

    private val bigArraySeed = listOf(
        121,243,55,234,103,36,47,228,30,231,106,6,115,95,78,101,250,207,198,50,139,227,220,105,97,143,34,28,194,215,18,100,159,160,43,8,169,217,180,120,247,45,90,11,27,197,46,3,84,72,5,68,62,56,221,75,144,79,73,161,178,81,64,187,134,117,186,118,16,241,130,71,89,147,122,129,65,40,88,150,110,219,199,255,181,254,48,4,195,248,208,32,116,167,69,201,17,124,125,104,96,83,80,127,236,108,154,126,204,15,20,135,112,158,13,1,188,164,210,237,222,98,212,77,253,42,170,202,26,22,29,182,251,10,173,152,58,138,54,141,185,33,157,31,252,132,233,235,102,196,191,223,240,148,39,123,92,82,128,109,57,24,38,113,209,245,2,119,153,229,189,214,230,174,232,63,52,205,86,140,66,175,111,171,246,133,238,193,99,60,74,91,225,51,76,37,145,211,166,151,213,206,0,200,244,176,218,44,184,172,49,216,93,168,53,21,183,41,67,85,224,155,226,242,87,177,146,70,190,12,162,19,137,114,25,165,163,192,23,59,9,94,179,107,35,7,142,131,239,203,149,136,61,249,14,156,
    )
    private val sortIndex = listOf(18,20,52,26,30,34,58,38,40,53,42,21,27,54,55,31,35,57,39,41,43,22,28,32,60,36,23,29,33,37,44,45,59,46,47,48,49,50,24,25,65,66,70,71)
    private val sortIndex2 = listOf(18,20,26,30,34,38,40,42,21,27,31,35,39,41,43,22,28,32,36,23,29,33,37,44,45,46,47,48,49,50,24,25,52,53,54,55,57,58,59,60,65,66,70,71)

    fun sign(params: String, body: String = ""): String {
        val bigArray = bigArraySeed.toMutableList()
        val start = System.currentTimeMillis()
        val array1 = paramsToArray(params, true, nested = true)
        val array2 = paramsToArray(body, true, nested = true)
        val rc4Text = rc4(UA_KEY, UA).toString(Charsets.ISO_8859_1)
        val array3 = paramsToArray(base64Encode(rc4Text, 1), false, nested = false)
        val end = System.currentTimeMillis()

        val dir = mutableMapOf<Int, Any?>(
            8 to 3,
            15 to mapOf(
                "aid" to 6383, "pageId" to 0, "boe" to false, "ddrt" to 8.5,
                "paths" to listOf("^/webcast/", "^/aweme/v1/", "^/aweme/v2/", "/v1/message/send", "^/live/", "^/captcha/", "^/ecom/"),
                "track" to mapOf("mode" to 0, "delay" to 300, "paths" to emptyList<String>()),
                "dump" to true, "rpU" to "",
            ),
            18 to 44, 19 to listOf(1, 0, 1, 0, 1),
            66 to 0, 69 to 0, 70 to 0, 71 to 0,
        )
        dir[20] = (start ushr 24) and 255
        dir[21] = (start ushr 16) and 255
        dir[22] = (start ushr 8) and 255
        dir[23] = start.toInt() and 255
        dir[24] = jsShiftRight(start, 32)
        dir[25] = jsShiftRight(start, 40)
        dir[26] = (0 ushr 24) and 255; dir[27] = (0 ushr 16) and 255; dir[28] = (0 ushr 8) and 255; dir[29] = 0 and 255
        dir[30] = (1 / 256) and 255; dir[31] = 1 % 256; dir[32] = (1 ushr 24) and 255; dir[33] = (1 ushr 16) and 255
        dir[34] = (14 ushr 24) and 255; dir[35] = (14 ushr 16) and 255; dir[36] = (14 ushr 8) and 255; dir[37] = 14 and 255
        dir[38] = array1[21]; dir[39] = array1[22]
        dir[40] = array2[21]; dir[41] = array2[22]
        dir[42] = array3[23]; dir[43] = array3[24]
        dir[44] = (end ushr 24) and 255; dir[45] = (end ushr 16) and 255
        dir[46] = (end ushr 8) and 255; dir[47] = end.toInt() and 255
        dir[48] = dir[8]; dir[49] = jsShiftRight(end, 32); dir[50] = jsShiftRight(end, 40)
        dir[51] = 0; dir[52] = 0; dir[53] = 0; dir[54] = 0; dir[55] = 0
        dir[56] = 6383; dir[57] = 6383 and 255; dir[58] = (6383 ushr 8) and 255
        dir[59] = (6383 ushr 16) and 255; dir[60] = (6383 ushr 24) and 255

        val fingerprint = browserFingerprint()
        dir[64] = fingerprint.length; dir[65] = fingerprint.length

        val sorted = sortIndex.map { (dir[it] as? Number)?.toInt() ?: 0 }.toMutableList()
        val edge = fingerprint.map { it.code }
        sorted.addAll(edge)
        var xor = 0
        sortIndex2.forEachIndexed { index, key ->
            val value = (dir[key] as? Number)?.toInt() ?: 0
            xor = if (index == 0) value else xor xor value
        }
        sorted.add(xor)

        val transformed = transformBytes(bigArray, sorted)
        val abogusBytes = randomBytes(3) + transformed
        return "$params&a_bogus=${abogusEncode(abogusBytes, 0)}"
    }

    private fun paramsToArray(param: String, addSalt: Boolean, nested: Boolean): List<Int> {
        val input = if (addSalt) param + SALT else param
        var digest = Sm3.digest(input.toByteArray(Charsets.UTF_8))
        if (nested) digest = Sm3.digest(digest)
        return digest.map { it.toInt() and 0xFF }
    }

    private fun transformBytes(bigArray: MutableList<Int>, bytes: List<Int>): String {
        val out = StringBuilder()
        var indexB = bigArray[1]
        var initial = 0
        var next = 0
        bytes.forEachIndexed { index, code ->
            var sum: Int
            if (index == 0) {
                initial = bigArray[indexB]
                sum = indexB + initial
                bigArray[1] = initial
                bigArray[indexB] = indexB
            } else {
                sum = initial + next
            }
            sum %= bigArray.size
            val picked = bigArray[sum]
            out.append((code xor picked).toChar())
            next = bigArray[(index + 2) % bigArray.size]
            val nextSum = (indexB + next) % bigArray.size
            initial = bigArray[nextSum]
            bigArray[nextSum] = bigArray[(index + 2) % bigArray.size]
            bigArray[(index + 2) % bigArray.size] = initial
            indexB = nextSum
        }
        return out.toString()
    }

    private fun base64Encode(input: String, alphabetIndex: Int): String {
        var binary = input.map { it.code }.joinToString("") { it.toString(2).padStart(8, '0') }
        val padding = (6 - binary.length % 6) % 6
        binary += "0".repeat(padding)
        val alphabet = if (alphabetIndex == 1) ALPHABET_1 else ALPHABET_0
        val indices = binary.chunked(6).map { Integer.parseInt(it, 2) }
        var output = indices.joinToString("") { alphabet[it].toString() }
        output += "=".repeat(padding / 2)
        return output
    }

    private fun abogusEncode(input: String, alphabetIndex: Int): String {
        val alphabet = if (alphabetIndex == 1) ALPHABET_1 else ALPHABET_0
        val out = StringBuilder()
        var i = 0
        while (i < input.length) {
            val n = when {
                i + 2 < input.length -> (input[i].code shl 16) or (input[i + 1].code shl 8) or input[i + 2].code
                i + 1 < input.length -> (input[i].code shl 16) or (input[i + 1].code shl 8)
                else -> input[i].code shl 16
            }
            val shifts = listOf(18, 12, 6, 0)
            val masks = listOf(0xFC0000, 0x03F000, 0x0FC0, 0x3F)
            shifts.forEachIndexed { j, shift ->
                if (shift == 6 && i + 1 >= input.length) return@forEachIndexed
                if (shift == 0 && i + 2 >= input.length) return@forEachIndexed
                out.append(alphabet[(n and masks[j]) shr shift])
            }
            i += 3
        }
        val pad = (4 - out.length % 4) % 4
        out.append("=".repeat(pad))
        return out.toString()
    }

    private fun rc4(key: ByteArray, plaintext: String): ByteArray {
        val s = MutableList(256) { it }
        var j = 0
        for (i in 0 until 256) {
            j = (j + s[i] + key[i % key.size].toInt()) % 256
            val t = s[i]; s[i] = s[j]; s[j] = t
        }
        var i = 0; j = 0
        return plaintext.map { c ->
            i = (i + 1) % 256
            j = (j + s[i]) % 256
            val t = s[i]; s[i] = s[j]; s[j] = t
            val k = s[(s[i] + s[j]) % 256]
            (c.code xor k).toByte()
        }.toByteArray()
    }

    private fun browserFingerprint(): String {
        val innerWidth = 1024 + random.nextInt(1920 - 1024 + 1)
        val innerHeight = 768 + random.nextInt(1080 - 768 + 1)
        val outerWidth = innerWidth + (24 + random.nextInt(32 - 24 + 1))
        val outerHeight = innerHeight + (75 + random.nextInt(90 - 75 + 1))
        val screenY = if (random.nextBoolean()) 0 else 30
        val sizeWidth = 1024 + random.nextInt(1920 - 1024 + 1)
        val sizeHeight = 768 + random.nextInt(1080 - 768 + 1)
        val availWidth = 1280 + random.nextInt(1920 - 1280 + 1)
        val availHeight = 800 + random.nextInt(1080 - 800 + 1)
        return "$innerWidth|$innerHeight|$outerWidth|$outerHeight|0|$screenY|0|0|$sizeWidth|$sizeHeight|$availWidth|$availHeight|$innerWidth|$innerHeight|24|24|Win32"
    }

    private fun randomBytes(length: Int): String {
        val sb = StringBuilder()
        repeat(length) {
            val rd = random.nextInt(10000)
            sb.append(((rd and 255) and 170) or 1)
            sb.append(((rd and 255) and 85) or 2)
            sb.append(((rd ushr 8) and 170) or 5)
            sb.append(((rd ushr 8) and 85) or 40)
        }
        return sb.toString()
    }

    private fun jsShiftRight(value: Long, n: Int): Int = ((value and 0xFFFFFFFFL) ushr n).toInt()

    internal fun sm3Hex(input: String): String =
        Sm3.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    private object Sm3 {
        private val iv = uintArrayOf(
            0x7380166FU, 0x4914B2B9U, 0x172442D7U, 0xDA8A0600U,
            0xA96F30BCU, 0x163138AAU, 0xE38DEE4DU, 0xB0FB0E4EU,
        )

        fun digest(input: ByteArray): ByteArray {
            val bitLength = input.size * 8
            var padLength = bitLength % 512
            padLength = if (padLength >= 448) 512 - (padLength % 448) - 1 else 448 - padLength - 1
            val size = (bitLength + padLength + 1 + 64) / 8
            val padded = ByteArray(size)
            input.copyInto(padded)
            padded[input.size] = 0x80.toByte()
            val high = ((bitLength.toLong() ushr 32) and 0xFFFFFFFFL).toInt()
            val low = bitLength
            padded[size - 8] = (high ushr 24).toByte(); padded[size - 7] = (high ushr 16).toByte()
            padded[size - 6] = (high ushr 8).toByte(); padded[size - 5] = high.toByte()
            padded[size - 4] = (low ushr 24).toByte(); padded[size - 3] = (low ushr 16).toByte()
            padded[size - 2] = (low ushr 8).toByte(); padded[size - 1] = low.toByte()

            val w = UIntArray(68); val m = UIntArray(64); val v = iv.copyOf()
            for (block in 0 until size / 64) {
                w.fill(0U); m.fill(0U)
                val start = 16 * block
                for (j in 0 until 16) {
                    val off = (start + j) * 4
                    w[j] = (((padded[off].toInt() and 0xFF) shl 24) or
                        ((padded[off + 1].toInt() and 0xFF) shl 16) or
                        ((padded[off + 2].toInt() and 0xFF) shl 8) or
                        (padded[off + 3].toInt() and 0xFF)).toUInt()
                }
                for (j in 16 until 68) {
                    w[j] = p1((w[j - 16] xor w[j - 9]) xor rotl(w[j - 3], 15)) xor rotl(w[j - 13], 7) xor w[j - 6]
                }
                for (j in 0 until 64) m[j] = w[j] xor w[j + 4]

                var a = v[0]; var b = v[1]; var c = v[2]; var d = v[3]
                var e = v[4]; var f = v[5]; var g = v[6]; var h = v[7]
                for (j in 0 until 64) {
                    val t = if (j < 16) 0x79CC4519U else 0x7A879D8AU
                    val ss1 = rotl(rotl(a, 12) + e + rotl(t, j), 7)
                    val ss2 = ss1 xor rotl(a, 12)
                    val tt1 = (if (j < 16) (a xor b xor c) else ((a and b) or (a and c) or (b and c))) + d + ss2 + m[j]
                    val tt2 = (if (j < 16) (e xor f xor g) else ((e and f) or ((e.inv()) and g))) + h + ss1 + w[j]
                    d = c; c = rotl(b, 9); b = a; a = tt1
                    h = g; g = rotl(f, 19); f = e; e = p0(tt2)
                }
                v[0] = v[0] xor a; v[1] = v[1] xor b; v[2] = v[2] xor c; v[3] = v[3] xor d
                v[4] = v[4] xor e; v[5] = v[5] xor f; v[6] = v[6] xor g; v[7] = v[7] xor h
            }
            return ByteArray(32) { i ->
                ((v[i / 4] shr ((3 - i % 4) * 8)) and 0xFFU).toByte()
            }
        }

        private fun rotl(x: UInt, n: Int): UInt = (x shl n) or (x shr (32 - n))
        private fun p0(x: UInt): UInt = x xor rotl(x, 9) xor rotl(x, 17)
        private fun p1(x: UInt): UInt = x xor rotl(x, 15) xor rotl(x, 23)
    }
}
