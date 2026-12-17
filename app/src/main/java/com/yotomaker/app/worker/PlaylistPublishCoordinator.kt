package com.yotomaker.app.worker

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.yotomaker.app.data.cloud.PlaylistDraftEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Abstraction for scheduling playlist publish work so ViewModels stay pure-JVM testable.
 */
interface PlaylistPublishEnqueuer {
    fun enqueuePublish(draftId: Long = PlaylistDraftEntity.DEFAULT_DRAFT_ID): UUID
    fun observePublishWork(): Flow<WorkInfo?>
}

/**
 * Schedules [PlaylistPublishWorker] using `ExistingWorkPolicy.KEEP` to prevent concurrent
 * duplicate uploads for the same active draft.
 */
class PlaylistPublishCoordinator(
    context: Context,
) : PlaylistPublishEnqueuer {

    private val workManager = WorkManager.getInstance(context.applicationContext ?: context)

    override fun enqueuePublish(draftId: Long): UUID {
        val request = OneTimeWorkRequestBuilder<PlaylistPublishWorker>()
            .setInputData(workDataOf(PlaylistPublishWorker.KEY_DRAFT_ID to draftId))
            .build()

        workManager.enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
        return request.id
    }

    override fun observePublishWork(): Flow<WorkInfo?> =
        workManager.getWorkInfosForUniqueWorkFlow(UNIQUE_WORK_NAME)
            .map { infos -> infos.firstOrNull() }

    companion object {
        const val UNIQUE_WORK_NAME = "yoto_publish_draft"
    }
}
