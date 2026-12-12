package io.github.mangi.eta.agent.display

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import android.os.ParcelFileDescriptor

/**
 * 只对 root helper 开放的取面通道：helper 通过 ActivityManager 外部取到本 provider 后
 * call("surface", …) 拿回当前活动 Surface（Bundle 里带 Surface，走 binder，跨进程可用）。
 *
 * 保护：调用方 UID 白名单（仅本应用 uid 与 root uid 0）+ 一次性随机 token 校验 + 按 owner
 * 分槽取面；普通第三方应用既过不了 UID 白名单，也拿不到 token。root(uid 0) 本身会绕过
 * 清单权限检查，所以这里不再叠加 signature 级权限，改用进程内 UID/Token 双校验。
 */
class VirtualScreenSurfaceProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val callerUid = Binder.getCallingUid()
        if (callerUid != Process.myUid() && callerUid != Process.ROOT_UID) return null
        if (method != METHOD_SURFACE) return null
        val token = extras?.getString(EXTRA_TOKEN) ?: return null
        if (token != VirtualScreenHostSurfaces.token) return null
        val owner = extras?.getString(VirtualScreenHostSurfaces.EXTRA_OWNER).orEmpty()
        val surface = VirtualScreenHostSurfaces.surfaceFor(owner) ?: return null
        return Bundle().apply {
            putString(EXTRA_HOST, VirtualScreenHostSurfaces.currentHost(owner).orEmpty())
            putString(VirtualScreenHostSurfaces.EXTRA_OWNER, owner)
            putParcelable(EXTRA_SURFACE, surface)
        }
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? = null

    companion object {
        const val METHOD_SURFACE = "surface"
        const val EXTRA_TOKEN = "token"
        const val EXTRA_SURFACE = "surface"
        const val EXTRA_HOST = "host"
    }
}
