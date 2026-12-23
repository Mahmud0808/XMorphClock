package com.drdisagree.xmorphclock.xposed.data

import com.drdisagree.xmorphclock.xposed.hook.HookEnv
import com.drdisagree.xmorphclock.xposed.hook.callMethod
import com.drdisagree.xmorphclock.xposed.hook.fieldValue
import com.drdisagree.xmorphclock.xposed.hook.hookAfter
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicReference

internal object TorchCamera {

    private const val CONTROLLER = "com.android.systemui.statusbar.policy.FlashlightControllerImpl"
    private const val REPOSITORY = "com.android.systemui.flashlight.data.repository.FlashlightRepositoryImpl"
    private const val ADD_CALLBACK = "addCallback"
    private const val START = "start"
    private const val CONTROLLER_CAMERA = "mCameraId"
    private const val REPOSITORY_INFO = "flashlightInfo"
    private const val REPOSITORY_CAMERA = "cameraId"
    private const val GET_VALUE = "getValue"

    private var installed = false

    @Volatile
    private var controller: WeakReference<Any>? = null

    @Volatile
    private var repository: WeakReference<Any>? = null

    val id: String?
        get() = controllerCamera() ?: repositoryCamera()

    @Synchronized
    fun install() {
        if (installed) return
        installed = true
        track(CONTROLLER, ADD_CALLBACK) { controller = it }
        track(REPOSITORY, START) { repository = it }
    }

    private fun track(name: String, method: String, onInstance: (WeakReference<Any>) -> Unit) {
        val type = HookEnv.findClass(name) ?: return
        val entryPoints = type.declaredConstructors.toList() + type.declaredMethods.filter { it.name == method }
        entryPoints.forEach { entry ->
            entry.hookAfter { chain, _ -> chain.thisObject?.let { onInstance(WeakReference(it)) } }
        }
    }

    private fun controllerCamera(): String? =
        when (val camera = controller?.get()?.fieldValue(CONTROLLER_CAMERA)) {
            is AtomicReference<*> -> camera.get() as? String
            else -> camera as? String
        }

    private fun repositoryCamera(): String? =
        repository?.get()?.fieldValue(REPOSITORY_INFO)?.callMethod(GET_VALUE)?.fieldValue(REPOSITORY_CAMERA) as? String
}
