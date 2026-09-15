package io.github.toyota32k.utils.lifecycle

import androidx.annotation.MainThread
import androidx.lifecycle.LifecycleOwner
import io.github.toyota32k.utils.IDisposable
import io.github.toyota32k.utils.UtLib

/**
 * １つのオーナーのライフサイクル内でのみ有効なリスナーを保持するクラス。
 * 任意の関数型を扱え、suspend関数にも対応可能。
 *
 * Listenersのライト版としても利用可能。
 * Listenersは、１つのlistenerインスタンスに、複数のライフサイクル（オーナー）に所属するリスナーが登録でき、
 * 各オーナー毎にライフサイクルを監視し、個別にdisposeすることができるが、実務上、ほとんどの場合、
 * 単一オーナーからのリスナーしか登録しないのでオーバースペックだった。
 */
class OwnedListeners<F: Function<Unit>>(owner: LifecycleOwner?=null) : LifecycleOwnerHolder(owner) {
    fun attach(owner: LifecycleOwner) {
        attachOwner(owner)
    }

    private fun cleanup() {
        functions.clear()
    }

    private val functions = mutableListOf<F>()
    private val toBeDeleted = mutableSetOf<F>()
    @Volatile
    private var busy = false

    @MainThread
    override fun detachOwner() {
        super.detachOwner()
        cleanup()
    }

    @MainThread
    fun add(fn:F) : IDisposable {
        functions.add(fn)
        return IDisposable { remove(fn) }
    }

    fun remove(fn:F) {
        if(!busy) {
            functions.remove(fn)
        } else {
            toBeDeleted.add(fn)
        }
    }
    private inline fun guard(block: () -> Unit) {
        busy = true
        try {
            block()
        } catch (e: Throwable) {
            UtLib.logger.error(e)
        } finally {
            busy = false
            if (toBeDeleted.isNotEmpty()) {
                functions.removeAll(toBeDeleted)
                toBeDeleted.clear()
            }
        }
    }

    // 非suspend版
    fun invoke(caller: (F) -> Unit) = guard {
        functions.forEach { caller(it) }
    }

    // suspend版
    // Fが suspend関数の場合には、こちらを使用する。
    suspend fun invokeAsync(caller: suspend (F) -> Unit) = guard {
        functions.forEach { caller(it) }   // suspend呼び出しOK
    }
}