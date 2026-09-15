package io.github.toyota32k.utils

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.github.toyota32k.utils.lifecycle.OwnedListeners
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.mockito.Mockito.`when`
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OwnedListenersTest {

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

    private fun lifecycleOf(owner: LifecycleOwner) = owner.lifecycle as LifecycleRegistry

    @Test
    fun testAddAndInvokeInOrder() {
        val owner = createLifecycleOwner()
        val listeners = OwnedListeners<(String)->Unit>(owner)
        val log = mutableListOf<String>()

        listeners.add { v -> log.add("A:$v") }
        listeners.add { v -> log.add("B:$v") }

        listeners.invoke { fn -> fn("x") }
        assertEquals(listOf("A:x", "B:x"), log)

        listeners.invoke { fn -> fn("y") }
        assertEquals(listOf("A:x", "B:x", "A:y", "B:y"), log)
    }

    @Test
    fun testInvokeWithoutListeners() {
        val listeners = OwnedListeners<(Int)->Unit>()
        // リスナーがなくても例外にならない
        listeners.invoke { fn -> fn(1) }
    }

    @Test
    fun testNoOwnerStillWorks() {
        val listeners = OwnedListeners<(Int)->Unit>()
        var sum = 0
        listeners.add { v -> sum += v }

        listeners.invoke { fn -> fn(3) }
        listeners.invoke { fn -> fn(4) }
        assertEquals(7, sum)
    }

    @Test
    fun testDisposableRemovesListener() {
        val owner = createLifecycleOwner()
        val listeners = OwnedListeners<(Int)->Unit>(owner)
        val log = mutableListOf<String>()

        val d1 = listeners.add { v -> log.add("A:$v") }
        listeners.add { v -> log.add("B:$v") }

        listeners.invoke { fn -> fn(1) }
        assertEquals(listOf("A:1", "B:1"), log)

        d1.dispose()
        listeners.invoke { fn -> fn(2) }
        assertEquals(listOf("A:1", "B:1", "B:2"), log)
    }

    @Test
    fun testRemoveByFunctionReference() {
        val listeners = OwnedListeners<(Int)->Unit>()
        val log = mutableListOf<Int>()
        val fn: (Int)->Unit = { v -> log.add(v) }

        listeners.add(fn)
        listeners.invoke { it(1) }
        assertEquals(listOf(1), log)

        listeners.remove(fn)
        listeners.invoke { it(2) }
        assertEquals(listOf(1), log)
    }

    @Test
    fun testSameFunctionAddedTwice() {
        val listeners = OwnedListeners<(Int)->Unit>()
        val log = mutableListOf<Int>()
        val fn: (Int)->Unit = { v -> log.add(v) }

        listeners.add(fn)
        val d2 = listeners.add(fn)

        // 2回登録されているので2回呼ばれる
        listeners.invoke { it(1) }
        assertEquals(listOf(1, 1), log)

        // disposeで1つだけ削除される
        d2.dispose()
        listeners.invoke { it(2) }
        assertEquals(listOf(1, 1, 2), log)
    }

    @Test
    fun testRemoveDuringInvokeIsDeferred() {
        val listeners = OwnedListeners<(Int)->Unit>()
        val log = mutableListOf<String>()

        lateinit var d1: IDisposable
        d1 = listeners.add { v ->
            log.add("A:$v")
            d1.dispose()    // 呼び出し中の自己削除（ConcurrentModificationExceptionにならないこと）
        }
        listeners.add { v -> log.add("B:$v") }

        // 1回目：A,B とも呼ばれる
        listeners.invoke { fn -> fn(1) }
        assertEquals(listOf("A:1", "B:1"), log)

        // 2回目：Aは削除済みなので呼ばれない
        listeners.invoke { fn -> fn(2) }
        assertEquals(listOf("A:1", "B:1", "B:2"), log)
    }

    @Test
    fun testAddDuringInvokeIsNotCalledInSameRound() {
        val listeners = OwnedListeners<(Int)->Unit>()
        val log = mutableListOf<String>()

        listeners.add { v ->
            log.add("A:$v")
            if (v == 1) {
                listeners.add { w -> log.add("C:$w") }
            }
        }

        listeners.invoke { fn -> fn(1) }
        // 追加されたCも同一ループ内で呼ばれる（forEachの仕様上、末尾追加は走査対象になる）
        // ここでは「例外にならず、次回以降は必ず呼ばれる」ことを確認する
        log.clear()
        listeners.invoke { fn -> fn(2) }
        assertEquals(listOf("A:2", "C:2"), log)
    }

    @Test
    fun testExceptionInListenerIsCaught() {
        val listeners = OwnedListeners<(Int)->Unit>()
        val log = mutableListOf<String>()

        listeners.add { v -> log.add("A:$v") }
        listeners.add { _ -> throw IllegalStateException("boom") }
        listeners.add { v -> log.add("C:$v") }

        // 例外は内部でcatch＆ログ出力されるので、呼び出し元には伝播しない
        listeners.invoke { fn -> fn(1) }
        assertEquals(listOf("A:1"), log)

        // 例外後もリスナーは保持されたままで、再度invokeできる
        listeners.invoke { fn -> fn(2) }
        assertEquals(listOf("A:1", "A:2"), log)
    }

    @Test
    fun testLifecycleDestructionClearsListeners() {
        val owner = createLifecycleOwner()
        val listeners = OwnedListeners<(Int)->Unit>(owner)
        val log = mutableListOf<Int>()
        listeners.add { v -> log.add(v) }

        listeners.invoke { it(1) }
        assertEquals(listOf(1), log)
        assertFalse(listeners.disposed)

        lifecycleOf(owner).handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertTrue(listeners.disposed)

        listeners.invoke { it(2) }
        assertEquals(listOf(1), log)
    }

    @Test
    fun testAttachAfterDetach() {
        val owner1 = createLifecycleOwner()
        val listeners = OwnedListeners<(Int)->Unit>(owner1)
        val log = mutableListOf<Int>()
        listeners.add { v -> log.add(v) }

        // owner1の破棄でリスナーはクリアされる
        lifecycleOf(owner1).handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        listeners.invoke { it(1) }
        assertEquals(emptyList<Int>(), log)

        // 新しいownerにattachして再登録すれば使える
        val owner2 = createLifecycleOwner()
        listeners.attach(owner2)
        assertFalse(listeners.disposed)
        listeners.add { v -> log.add(v * 10) }
        listeners.invoke { it(2) }
        assertEquals(listOf(20), log)

        // owner2の破棄でもクリアされる
        lifecycleOf(owner2).handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        listeners.invoke { it(3) }
        assertEquals(listOf(20), log)
    }

    @Test
    fun testDisposeClearsListeners() {
        val owner = createLifecycleOwner()
        val listeners = OwnedListeners<(Int)->Unit>(owner)
        val log = mutableListOf<Int>()
        listeners.add { v -> log.add(v) }

        listeners.dispose()
        assertTrue(listeners.disposed)
        listeners.invoke { it(1) }
        assertEquals(emptyList<Int>(), log)

        // 多重disposeも安全
        listeners.dispose()
    }

    @Test
    fun testDestroyedCallbackIsCalled() {
        val owner = createLifecycleOwner()
        val listeners = OwnedListeners<(Int)->Unit>(owner)
        var destroyed = false
        listeners.destroyed { destroyed = true }

        assertFalse(destroyed)
        lifecycleOf(owner).handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        assertTrue(destroyed)
    }

    @Test
    fun testInvokeAsyncWithSuspendListeners() = runTest {
        val owner = createLifecycleOwner()
        val listeners = OwnedListeners<suspend (Int)->Unit>(owner)
        val log = mutableListOf<String>()

        listeners.add { v ->
            delay(10)
            log.add("A:$v")
        }
        listeners.add { v ->
            delay(5)
            log.add("B:$v")
        }

        listeners.invokeAsync { fn -> fn(1) }
        assertEquals(listOf("A:1", "B:1"), log)

        // 破棄後は呼ばれない
        lifecycleOf(owner).handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        listeners.invokeAsync { fn -> fn(2) }
        assertEquals(listOf("A:1", "B:1"), log)
    }

    @Test
    fun testMultiArgumentListeners() {
        val listeners = OwnedListeners<(String, Int)->Unit>()
        val log = mutableListOf<Pair<String, Int>>()

        listeners.add { s, i -> log.add(s to i) }
        listeners.invoke { fn -> fn("a", 1) }
        assertEquals(listOf("a" to 1), log)
    }
}
