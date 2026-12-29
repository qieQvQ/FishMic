package cn.myfishai.fishmic

import android.graphics.BitmapFactory
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class WirelessTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun rejectsInvalidCodes() {
        assertFalse(Lan.save(app, "https://example.org"))
        assertFalse(Lan.save(app, "FM1|127.0.0.1|" + "A".repeat(44) + "|" + "A".repeat(44)))
    }

    // With qa/FishMic.Check --wifi. Never requests RECORD_AUDIO or starts a recorder.
    @Test fun wifiRoundTrip() {
        val fixture = app.getFileStreamPath("fixture.png")
        assumeTrue(app.packageName.endsWith(".dev") && fixture.isFile)
        val bmp = BitmapFactory.decodeFile(fixture.absolutePath)
        fixture.delete()
        val px = IntArray(bmp.width * bmp.height)
        bmp.getPixels(px, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(bmp.width, bmp.height, px)))
        val code = QRCodeReader().decode(bitmap).text
        try {
            assertTrue("QR rejected", Lan.save(app, code))
            assertTrue(Lan.paired(app))
            assertTrue("discovery", Lan.discoverStored(app) in code.split('|')[1].split(','))
            val silence = ByteArray(960)
            var sessions = 0
            var retries = 0
            try {
                // Exercise the exact reconnect loop used by MicService. The peer
                // restarts on frame 125, then revokes this credential on frame 250.
                Lan.stream(app, { retries > 5 }, { retries++ }) { link ->
                    sessions++
                    repeat(400) { link.send(silence); Thread.sleep(10) }
                }
                fail("Expected old QR to be rejected")
            } catch (_: Lan.PairingExpired) {
                assertEquals(2, sessions)
                assertTrue(retries >= 2)
            }
        } finally { Lan.forget(app) }
    }
}
