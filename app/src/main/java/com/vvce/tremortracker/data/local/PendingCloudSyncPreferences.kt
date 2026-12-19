package com.vvce.tremortracker.data.local

import android.content.Context

/**
 * Tracks offline/queued Supabase `tremor_records` operations (pending uploads, deletes,
 * clear-all cutoff, and last active signed-in user) so local History and cloud records stay
 * strictly consistent even when deleting offline or immediately before Tracker AI runs.
 */
class PendingCloudSyncPreferences(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(
        "pending_cloud_sync_prefs",
        Context.MODE_PRIVATE
    )

    private fun keyPendingDeletes(userId: String) = "pending_deletes_$userId"
    private fun keyPendingUploads(userId: String) = "pending_uploads_$userId"
    private fun keyPendingClearAll(userId: String) = "pending_clear_all_$userId"
    private fun keyNeedsReconcile(userId: String) = "needs_reconcile_$userId"

    @Synchronized
    fun getLastOwnerUserId(): String? = prefs.getString("last_owner_user_id", null)

    @Synchronized
    fun setLastOwnerUserId(userId: String) {
        prefs.edit().putString("last_owner_user_id", userId).apply()
    }

    @Synchronized
    fun clearLastOwnerUserId() {
        prefs.edit().remove("last_owner_user_id").apply()
    }

    @Synchronized
    fun getPendingDeleteIds(userId: String): Set<String> =
        prefs.getStringSet(keyPendingDeletes(userId), emptySet())?.toSet() ?: emptySet()

    @Synchronized
    fun addPendingDeleteId(userId: String, remoteId: String) {
        val nextDeletes = getPendingDeleteIds(userId).toMutableSet().apply { add(remoteId) }
        val nextUploads = getPendingUploadIds(userId).toMutableSet().apply { remove(remoteId) }
        prefs.edit()
            .putStringSet(keyPendingDeletes(userId), nextDeletes)
            .putStringSet(keyPendingUploads(userId), nextUploads)
            .apply()
    }

    @Synchronized
    fun removePendingDeleteIds(userId: String, remoteIds: Collection<String>) {
        if (remoteIds.isEmpty()) return
        val next = getPendingDeleteIds(userId).toMutableSet().apply { removeAll(remoteIds.toSet()) }
        prefs.edit().putStringSet(keyPendingDeletes(userId), next).apply()
    }

    @Synchronized
    fun getPendingUploadIds(userId: String): Set<String> =
        prefs.getStringSet(keyPendingUploads(userId), emptySet())?.toSet() ?: emptySet()

    @Synchronized
    fun addPendingUploadId(userId: String, remoteId: String) {
        val next = getPendingUploadIds(userId).toMutableSet().apply { add(remoteId) }
        prefs.edit().putStringSet(keyPendingUploads(userId), next).apply()
    }

    @Synchronized
    fun removePendingUploadId(userId: String, remoteId: String) {
        val next = getPendingUploadIds(userId).toMutableSet().apply { remove(remoteId) }
        prefs.edit().putStringSet(keyPendingUploads(userId), next).apply()
    }

    @Synchronized
    fun getPendingClearAllBeforeIso(userId: String): String? =
        prefs.getString(keyPendingClearAll(userId), null)

    @Synchronized
    fun setPendingClearAllBeforeIso(userId: String, cutoffIso: String) {
        prefs.edit()
            .putString(keyPendingClearAll(userId), cutoffIso)
            .remove(keyPendingDeletes(userId))
            .remove(keyPendingUploads(userId))
            .putBoolean(keyNeedsReconcile(userId), false)
            .apply()
    }

    @Synchronized
    fun clearPendingClearAll(userId: String) {
        prefs.edit().remove(keyPendingClearAll(userId)).apply()
    }

    @Synchronized
    fun setNeedsReconcile(userId: String, needed: Boolean) {
        prefs.edit().putBoolean(keyNeedsReconcile(userId), needed).apply()
    }

    @Synchronized
    fun needsReconcile(userId: String): Boolean =
        prefs.getBoolean(keyNeedsReconcile(userId), false)

    @Synchronized
    fun hasAnyPendingWork(userId: String): Boolean =
        getPendingClearAllBeforeIso(userId) != null ||
            getPendingDeleteIds(userId).isNotEmpty() ||
            getPendingUploadIds(userId).isNotEmpty() ||
            needsReconcile(userId)
}
