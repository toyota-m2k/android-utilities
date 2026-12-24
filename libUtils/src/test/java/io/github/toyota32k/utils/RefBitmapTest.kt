package io.github.toyota32k.utils

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.toyota32k.utils.android.RefBitmap
import io.github.toyota32k.utils.android.RefBitmap.Companion.toRef
import io.github.toyota32k.utils.android.RefBitmapHolder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE)
class RefBitmapTest {
    private fun createBitmap(): Bitmap = Bitmap.createBitmap(4, 3, Bitmap.Config.ARGB_8888)

    private fun returnFromUse(ref: RefBitmap): Int {
        ref.use<Unit> { return it.width }
        return -1
    }

    @Test
    fun useReleasesReferenceOnSuccess() {
        val bitmap = createBitmap()
        val holder = RefBitmapHolder(bitmap.toRef())
        assertEquals(4, holder.get().use { it.width })
        assertFalse(bitmap.isRecycled)
        holder.reset()
        assertTrue(bitmap.isRecycled)
    }

    @Test
    fun useReleasesReferenceOnNonLocalReturn() {
        val bitmap = createBitmap()
        val holder = RefBitmapHolder(bitmap.toRef())
        assertEquals(4, returnFromUse(holder.get()))
        assertFalse(bitmap.isRecycled)
        holder.reset()
        assertTrue(bitmap.isRecycled)
    }

    @Test
    fun useReleasesReferenceOnceOnException() {
        val bitmap = createBitmap()
        val holder = RefBitmapHolder(bitmap.toRef())
        assertThrows(IllegalArgumentException::class.java) {
            holder.get().use<Unit> { throw IllegalArgumentException() }
        }
        assertFalse(bitmap.isRecycled)
        holder.reset()
        assertTrue(bitmap.isRecycled)
    }

    @Test
    fun useWithDefaultReleasesReference() {
        val bitmap = createBitmap()
        val holder = RefBitmapHolder(bitmap.toRef())
        assertEquals(4, holder.get().use(-1) { it.width })
        assertEquals(-1, holder.get().use(-1) { throw IllegalArgumentException() })
        assertFalse(bitmap.isRecycled)
        holder.reset()
        assertTrue(bitmap.isRecycled)
    }

    @Test
    fun useRecyclesBitmapHeldByNobody() {
        val bitmap = createBitmap()
        val ref = bitmap.toRef()
        ref.use { assertFalse(it.isRecycled) }
        assertTrue(bitmap.isRecycled)
        assertFalse(ref.hasBitmap)
    }
}
