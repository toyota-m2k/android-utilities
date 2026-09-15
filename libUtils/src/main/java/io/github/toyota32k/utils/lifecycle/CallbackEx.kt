package io.github.toyota32k.utils.lifecycle

import androidx.lifecycle.LifecycleOwner

/**
 * suspend関数対応のCallbackクラス
 * 非suspend関数も登録できるが、それは Callbackクラスで間に合うよ。
 */
class CallbackEx<R,F:Function<R>>(owner: LifecycleOwner?, private var callback:F?) : LifecycleOwnerHolder(owner) {
    constructor():this(null, null)
    constructor(owner: LifecycleOwner):this(owner, null)

    fun set(owner: LifecycleOwner, fn:F) {
        dispose()
        callback = fn
        attachOwner(owner)
    }

    override fun detachOwner() {
        super.detachOwner()
        callback = null
    }

    fun invoke(caller: (F)->R) :R? {
        return caller(callback?:return null)
    }

    suspend fun invokeAsync(caller: suspend (F)->R) :R? {
        return caller(callback?:return null)
    }
}