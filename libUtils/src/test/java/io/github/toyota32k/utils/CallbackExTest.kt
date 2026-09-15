package io.github.toyota32k.utils

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.github.toyota32k.utils.lifecycle.CallbackEx
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.mockito.Mockito
import org.mockito.Mockito.`when`

class CallbackExTest {

    @get:Rule
    val instantTaskExecutorRule = InstantTaskExecutorRule()

    // テスト用のLifecycleOwner
    private fun createLifecycleOwner(state: Lifecycle.State = Lifecycle.State.RESUMED): LifecycleOwner {
        val owner = Mockito.mock(LifecycleOwner::class.java)
        val lifecycle = LifecycleRegistry(owner)
        lifecycle.handleLifecycleEvent(when(state) {
            Lifecycle.State.CREATED -> Lifecycle.Event.ON_CREATE
            Lifecycle.State.STARTED -> Lifecycle.Event.ON_START
            Lifecycle.State.RESUMED -> Lifecycle.Event.ON_RESUME
            Lifecycle.State.DESTROYED -> Lifecycle.Event.ON_DESTROY
            else -> throw IllegalArgumentException("未対応のライフサイクル状態: $state")
        })
        `when`(owner.lifecycle).thenReturn(lifecycle)
        return owner
    }

    @Test
    fun testInvokeWithNormalFunction() {
        val owner = createLifecycleOwner()
        val callList = mutableListOf<String>()

        val callback = CallbackEx<Boolean, (String)->Boolean>(owner) { param ->
            callList.add(param)
            true
        }
        assertFalse(callback.disposed)

        val result1 = callback.invoke { fn -> fn("テスト1") }
        assertEquals(true, result1)
        assertEquals(listOf("テスト1"), callList)

        val result2 = callback.invoke { fn -> fn("テスト2") }
        assertEquals(true, result2)
        assertEquals(listOf("テスト1", "テスト2"), callList)

        // dispose後は呼び出されない
        callback.dispose()
        assertTrue(callback.disposed)
        val result3 = callback.invoke { fn -> fn("テスト3") }
        assertNull(result3)
        assertEquals(listOf("テスト1", "テスト2"), callList)
    }

    @Test
    fun testInvokeWithMultipleArguments() {
        val owner = createLifecycleOwner()

        val callback = CallbackEx<String, (Int, Int)->String>(owner) { a, b ->
            "${a + b}"
        }

        val result = callback.invoke { fn -> fn(3, 4) }
        assertEquals("7", result)
    }

    @Test
    fun testInvokeAsyncWithSuspendFunction() = runTest {
        val owner = createLifecycleOwner()
        val callList = mutableListOf<Int>()

        val callback = CallbackEx<String, suspend (Int)->String>(owner) { param ->
            delay(10)
            callList.add(param)
            "結果:$param"
        }

        val result1 = callback.invokeAsync { fn -> fn(1) }
        assertEquals("結果:1", result1)
        assertEquals(listOf(1), callList)

        // dispose後は呼び出されない
        callback.dispose()
        val result2 = callback.invokeAsync { fn -> fn(2) }
        assertNull(result2)
        assertEquals(listOf(1), callList)
    }

    @Test
    fun testEmptyCallback() = runTest {
        val callback = CallbackEx<String, suspend (Int)->String>()
        assertTrue(callback.disposed)

        assertNull(callback.invokeAsync { fn -> fn(42) })
        assertNull(callback.invoke { fn -> throw IllegalStateException("呼ばれてはいけない") })
    }

    @Test
    fun testOwnerOnlyConstructor() {
        val owner = createLifecycleOwner()
        val callback = CallbackEx<Int, (Int)->Int>(owner)

        // callback未設定なのでnull
        assertNull(callback.invoke { fn -> fn(1) })

        // 後からセットすれば呼び出せる
        callback.set(owner) { v -> v * 2 }
        assertEquals(10, callback.invoke { fn -> fn(5) })
    }

    @Test
    fun testSetCallbackReplacesPrevious() {
        val owner1 = createLifecycleOwner()
        val owner2 = createLifecycleOwner()
        val callList = mutableListOf<Pair<String, Int>>()

        val callback = CallbackEx<String, (Int)->String>(owner1) { param ->
            callList.add("callback1" to param)
            "結果1"
        }
        assertEquals("結果1", callback.invoke { fn -> fn(10) })

        callback.set(owner2) { param ->
            callList.add("callback2" to param)
            "結果2"
        }
        assertEquals("結果2", callback.invoke { fn -> fn(20) })
        assertEquals(listOf("callback1" to 10, "callback2" to 20), callList)

        // 古いownerが死んでも、新しいcallbackは生きている
        (owner1.lifecycle as LifecycleRegistry).handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertEquals("結果2", callback.invoke { fn -> fn(30) })
    }

    @Test
    fun testLifecycleDestructionDetachesCallback() {
        val owner = createLifecycleOwner()
        val lifecycle = owner.lifecycle as LifecycleRegistry
        val callList = mutableListOf<String>()

        val callback = CallbackEx<Unit, (String)->Unit>(owner) { param ->
            callList.add(param)
        }
        callback.invoke { fn -> fn("アクティブ") }
        assertEquals(listOf("アクティブ"), callList)

        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertTrue(callback.disposed)

        assertNull(callback.invoke { fn -> fn("破棄後") })
        assertEquals(listOf("アクティブ"), callList)
    }

    @Test
    fun testDestroyedCallbackIsCalled() {
        val owner = createLifecycleOwner()
        val lifecycle = owner.lifecycle as LifecycleRegistry
        var destroyed = false

        val callback = CallbackEx<Int, (Int)->Int>(owner) { it }
        callback.destroyed { destroyed = true }

        assertFalse(destroyed)
        lifecycle.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertTrue(destroyed)
    }

    @Test
    fun testMultipleDisposes() {
        val owner = createLifecycleOwner()
        val callback = CallbackEx<Int, (Int)->Int>(owner) { it * 2 }

        assertEquals(2, callback.invoke { fn -> fn(1) })

        callback.dispose()
        assertNull(callback.invoke { fn -> fn(2) })

        // 二度目のdisposeも安全
        callback.dispose()
        assertNull(callback.invoke { fn -> fn(3) })

        // disposeしてもsetで復活できる
        callback.set(owner) { it * 3 }
        assertEquals(9, callback.invoke { fn -> fn(3) })
    }

    @Test
    fun testCallerCanReturnValueWithoutCallingCallback() {
        val owner = createLifecycleOwner()
        var called = false
        val callback = CallbackEx<String, (Int)->String>(owner) { called = true; "内部" }

        // callerがcallbackを呼ばずに独自の値を返すこともできる
        val result = callback.invoke { "外部" }
        assertEquals("外部", result)
        assertFalse(called)
    }
}
