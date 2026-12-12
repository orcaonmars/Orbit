package com.hydrogen.ai.desktop

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Test

class DeskQrTest {
    @Test fun readsDenseDesktopCodesAcrossPayloadsSizesAndOrientations() {
        val random = Random(71)
        repeat(48) { index ->
            val key = random.nextBytes(32)
            val value = pairingInput(key, """["10.0.0.4","192.168.20.133","100.64.4.52"]""", TEST_NOW + index + 1, 18813 + index)
            val size = listOf(360, 520, 720)[index % 3]
            val grid = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
            val pixels = IntArray(size * size) {
                val x = it % size
                val y = it / size
                val bit = when (index % 4) {
                    0 -> grid[x, y]
                    1 -> grid[y, size - 1 - x]
                    2 -> grid[size - 1 - x, size - 1 - y]
                    else -> grid[size - 1 - y, x]
                }
                if (bit) 0xff141414.toInt() else 0xfff0f0f0.toInt()
            }
            val result = decodeDeskQr(size, size, pixels)
            assertEquals(value, result)
            assertEquals(18813 + index, DeskOffer.read(result, TEST_NOW).run { target(addresses.first()).port })
        }
    }
}
