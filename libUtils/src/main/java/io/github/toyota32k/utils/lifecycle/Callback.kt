package io.github.toyota32k.utils.lifecycle

import androidx.annotation.MainThread
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import io.github.toyota32k.utils.IDisposable

class Callback<T,R>(owner: LifecycleOwner?, private var callback:((T)->R)?)
 : LifecycleOwnerHolder(owner) {
    constructor(owner: LifecycleOwner):this(owner,null)
    constructor(): this(null,null)

    @MainThread
    fun set(owner: LifecycleOwner, fn:((T)->R)) {
        dispose()
        callback = fn
        attachOwner(owner)
    }

    @MainThread
    override fun detachOwner() {
        super.detachOwner()
        callback = null
    }

    @MainThread
    fun invoke(arg: T) :R? {
        return callback?.invoke(arg)
    }
}
