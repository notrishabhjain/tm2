package com.taskmind.data.db.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import androidx.room.Upsert
import com.taskmind.core.CallState
import com.taskmind.core.CaptureState
import com.taskmind.core.ReviewState
import com.taskmind.data.db.entity.ActivityLogEntity
import com.taskmind.data.db.entity.CallRecordEntity
import com.taskmind.data.db.entity.FingerprintEntity
import com.taskmind.data.db.entity.InferenceCallEntity
import com.taskmind.data.db.entity.ProjectEntity
import com.taskmind.data.db.entity.RawCaptureEntity
import com.taskmind.data.db.entity.ReviewItemEntity
import com.taskmind.data.db.entity.SeenPackageEntity
import com.taskmind.data.db.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface RawCaptureDao {

    /**
     * IGNORE, not REPLACE.
     *
     * The unique index on (sourceType, sourceRef) is what actually stops two
     * simultaneous call-end triggers from double-capturing a call, and REPLACE
     * would defeat it: it deletes the existing row and inserts a new one with a
     * different id, orphaning every task and review item that pointed at it.
     * IGNORE returns -1 for the loser of the race, which the caller reads as
     * "someone else got there first" and resolves by re-reading.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(capture: RawCaptureEntity): Long

    @Update
    suspend fun update(capture: RawCaptureEntity)

    @Query("SELECT * FROM raw_captures WHERE id = :id")
    suspend fun byId(id: String): RawCaptureEntity?

    @Query("SELECT * FROM raw_captures WHERE sourceType = :sourceType AND sourceRef = :sourceRef LIMIT 1")
    suspend fun bySourceRef(sourceType: String, sourceRef: String): RawCaptureEntity?

    /**
     * The newest message with these words from this sender: its plain key, or
     * the key of a repeat, which sorts between [base] and [end] (see SourceRef).
     */
    @Query("SELECT * FROM raw_captures WHERE sourceType = :sourceType AND sourceRef >= :base AND sourceRef < :end ORDER BY occurredAt DESC LIMIT 1")
    suspend fun latestOfWords(sourceType: String, base: String, end: String): RawCaptureEntity?

    @Query("SELECT * FROM raw_captures WHERE audioPath = :audioPath LIMIT 1")
    suspend fun byAudioPath(audioPath: String): RawCaptureEntity?

    /** One query for a whole screenful, rather than one per listed file. */
    @Query("SELECT * FROM raw_captures WHERE audioPath IN (:audioPaths)")
    suspend fun byAudioPaths(audioPaths: List<String>): List<RawCaptureEntity>

    /**
     * The work queue. Oldest first, so a backlog drain after a key is finally
     * configured produces tasks in the order the commitments were made
     * (spec 8.4).
     */
    @Query(
        """
        SELECT * FROM raw_captures
        WHERE state = :state
          AND (nextAttemptAt IS NULL OR nextAttemptAt <= :now)
        ORDER BY occurredAt ASC
        LIMIT :limit
        """,
    )
    suspend fun dueForState(state: CaptureState, now: Long, limit: Int): List<RawCaptureEntity>

    @Query("SELECT * FROM raw_captures WHERE state = :state ORDER BY occurredAt ASC LIMIT :limit")
    suspend fun byState(state: CaptureState, limit: Int): List<RawCaptureEntity>

    /**
     * When the next capture in [state] falls due: a chat that has not gone
     * quiet yet, a retry backing off, a provider cooldown. The instant lane
     * sets its timer by this, so nothing waits for the next periodic sweep.
     */
    @Query(
        """
        SELECT MIN(nextAttemptAt) FROM raw_captures
        WHERE state = :state AND nextAttemptAt IS NOT NULL AND nextAttemptAt > :now
        """,
    )
    suspend fun nextDueAfter(state: CaptureState, now: Long): Long?

    @Query("SELECT state, COUNT(*) as count FROM raw_captures GROUP BY state")
    fun observeStateCounts(): Flow<List<CaptureStateCount>>

    @Query("UPDATE raw_captures SET state = :state WHERE id = :id")
    suspend fun setState(id: String, state: CaptureState)

    /** Closes a capture with why it did not become a task (v1.41, see CaptureNotes). */
    @Query("UPDATE raw_captures SET state = :state, lastError = :note, nextAttemptAt = NULL WHERE id = :id")
    suspend fun setStateNote(id: String, state: CaptureState, note: String?)

    /**
     * Captures in any of [states] taken since [since], newest first: what the
     * "Not yet tasks" screen lists (v1.41).
     */
    @Query(
        """
        SELECT * FROM raw_captures
        WHERE state IN (:states) AND capturedAt >= :since
        ORDER BY occurredAt DESC
        LIMIT :limit
        """,
    )
    suspend fun recentInStates(states: List<String>, since: Long, limit: Int): List<RawCaptureEntity>

    /**
     * Makes every waiting message due this instant, with a fresh set of
     * attempts: what "Read now" is. A retry timer (30 s up to 6 h), a chat's
     * quiet minute and a rate-limit hold all live in nextAttemptAt, and the
     * work queue skips anything whose time has not come - so without this a
     * manual read woke the queue and the queue found nothing due.
     * Recordings still waiting for their transcript are not touched.
     */
    @Query(
        """
        UPDATE raw_captures
        SET nextAttemptAt = NULL, attemptCount = 0
        WHERE state = 'PENDING_EXTRACTION' AND rawText IS NOT NULL AND rawText != ''
        """,
    )
    suspend fun wakePending(): Int

    /**
     * Messages closed as "already read" since [since], oldest first. Before
     * 1.46.2 a message whose first read failed was closed this way on its
     * retry, so some of these were never read at all.
     */
    @Query(
        """
        SELECT * FROM raw_captures
        WHERE state = 'REJECTED' AND sourceType = 'NOTIFICATION'
          AND lastError LIKE 'duplicate: %' AND capturedAt >= :since
        ORDER BY occurredAt ASC
        LIMIT :limit
        """,
    )
    suspend fun recentDuplicates(since: Long, limit: Int): List<RawCaptureEntity>

    /**
     * How many other captures of exactly this message were really read (task
     * made, or read and judged not a task). A closed duplicate with none was
     * never read.
     */
    @Query(
        """
        SELECT COUNT(*) FROM raw_captures
        WHERE id != :id AND sourceApp IS :app AND contextLabel IS :label AND rawText = :text
          AND (state = 'DONE' OR (state = 'REJECTED' AND COALESCE(lastError, '') NOT LIKE 'duplicate: %'))
        """,
    )
    suspend fun countReadTwins(id: String, app: String?, label: String?, text: String): Int

    /** Back to the queue, as if new: read again on request (v1.41). */
    @Query("UPDATE raw_captures SET state = 'PENDING_EXTRACTION', attemptCount = 0, lastError = NULL, nextAttemptAt = NULL WHERE id = :id")
    suspend fun requeue(id: String)

    /**
     * Messages from the same app still waiting to be read, oldest first: the
     * candidates for one chat's burst. Filtered to the same chat by the caller.
     */
    @Query(
        """
        SELECT * FROM raw_captures
        WHERE sourceType = 'NOTIFICATION' AND sourceApp = :app AND state = :state
          AND occurredAt >= :from AND occurredAt <= :to AND id != :excludeId
        ORDER BY occurredAt ASC
        LIMIT :limit
        """,
    )
    suspend fun pendingFromApp(
        app: String,
        state: CaptureState,
        from: Long,
        to: Long,
        excludeId: String,
        limit: Int,
    ): List<RawCaptureEntity>

    /**
     * Earlier messages from the same app, newest first, for the chat context
     * the model sees with a message. Filtered to the same conversation by the
     * caller, which is why the limit is wider than the context itself.
     */
    @Query(
        """
        SELECT * FROM raw_captures
        WHERE sourceType = 'NOTIFICATION' AND sourceApp = :app
          AND occurredAt >= :from AND occurredAt <= :to
          AND id != :excludeId AND rawText IS NOT NULL
        ORDER BY occurredAt DESC
        LIMIT :limit
        """,
    )
    suspend fun recentFromApp(app: String, from: Long, to: Long, excludeId: String, limit: Int): List<RawCaptureEntity>

    @Query(
        """
        UPDATE raw_captures
        SET state = :state, attemptCount = :attemptCount, lastError = :error, nextAttemptAt = :nextAttemptAt
        WHERE id = :id
        """,
    )
    suspend fun setRetry(
        id: String,
        state: CaptureState,
        attemptCount: Int,
        error: String?,
        nextAttemptAt: Long?,
    )

    @Query("UPDATE raw_captures SET rawText = :text, state = :state WHERE id = :id")
    suspend fun setTranscript(id: String, text: String, state: CaptureState)

    @Query("UPDATE raw_captures SET partialText = :partial, chunkIndex = :chunkIndex, chunkTotal = :chunkTotal WHERE id = :id")
    suspend fun setChunkProgress(id: String, partial: String?, chunkIndex: Int, chunkTotal: Int)

    @Query("UPDATE raw_captures SET state = :to, nextAttemptAt = NULL WHERE state = :from")
    suspend fun releaseState(from: CaptureState, to: CaptureState)

    /**
     * Lets go of everything the old daily caps held back - v1.29 removed them -
     * each to the queue it belongs in: a call whose audio was never
     * transcribed goes back to transcription, everything else to extraction.
     *
     * It also rescues calls an older build stranded. Releasing a hold used to
     * put every held capture in the extraction queue, an untranscribed call
     * included, where it could only wait for text nothing would produce.
     */
    @Query(
        """
        UPDATE raw_captures
        SET state = CASE
                WHEN audioPath IS NOT NULL AND (rawText IS NULL OR rawText = '') THEN 'PENDING_TRANSCRIPTION'
                ELSE 'PENDING_EXTRACTION'
            END,
            nextAttemptAt = NULL
        WHERE state = 'BUDGET_HELD'
           OR (state = 'PENDING_EXTRACTION' AND audioPath IS NOT NULL AND (rawText IS NULL OR rawText = ''))
        """,
    )
    suspend fun releaseHeld(): Int

    /**
     * Puts failed recordings back in the queue with a clean slate.
     *
     * Two things separate this from [releaseState]. It clears attemptCount and
     * lastError, because a row that exhausted its five attempts would otherwise
     * fail again on the first pass and never actually retry - the button would
     * do nothing visible. And it touches only rows that have audio, so a
     * notification whose extraction failed is not moved into the transcription
     * queue where it can only fail differently.
     */
    @Query(
        """
        UPDATE raw_captures
        SET state = :to, nextAttemptAt = NULL, attemptCount = 0, lastError = NULL
        WHERE state = :from AND audioPath IS NOT NULL
        """,
    )
    suspend fun requeueRecordings(from: CaptureState, to: CaptureState)

    @Query("SELECT COUNT(*) FROM raw_captures WHERE state = :state AND audioPath IS NOT NULL")
    suspend fun countRecordingsInState(state: CaptureState): Int

    /**
     * Retires call captures from before the app drew its line.
     *
     * An upgrade inherits whatever the old build left queued, which on this
     * device was a backlog of thousands. Those rows already have an audioPath,
     * so without this they would be transcribed on the first run of the new
     * build - the exact bill the cutoff exists to prevent. REJECTED rather than
     * FAILED_PERMANENT: nothing went wrong, they are simply not this app's
     * business, and a failure count the user cannot act on is just noise.
     */
    @Query(
        """
        UPDATE raw_captures
        SET state = 'REJECTED', nextAttemptAt = NULL,
            lastError = 'recorded before TaskMind started watching'
        WHERE sourceType = 'CALL'
          AND occurredAt < :cutoffMillis
          AND state IN ('PENDING_TRANSCRIPTION', 'AWAITING_SELECTION', 'BUDGET_HELD', 'FAILED_PERMANENT')
        """,
    )
    suspend fun retireCallCapturesBefore(cutoffMillis: Long): Int

    @Query("SELECT COUNT(*) FROM raw_captures WHERE state = :state")
    suspend fun countByState(state: CaptureState): Int

    /** When the oldest capture in [state] was taken; null when there is none (v1.37.1). */
    @Query("SELECT MIN(capturedAt) FROM raw_captures WHERE state = :state")
    suspend fun oldestCapturedAt(state: CaptureState): Long?

    @Query("SELECT COUNT(*) FROM raw_captures")
    suspend fun total(): Int

    // -- retention (spec 6.3) ------------------------------------------------

    @Query("SELECT * FROM raw_captures WHERE capturedAt < :before AND state IN ('DONE', 'REJECTED', 'FAILED_PERMANENT')")
    suspend fun purgeable(before: Long): List<RawCaptureEntity>

    @Query("DELETE FROM raw_captures WHERE id IN (:ids)")
    suspend fun delete(ids: List<String>)

    @Query("SELECT * FROM raw_captures ORDER BY capturedAt DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<RawCaptureEntity>

    /** Messages, mails and transcripts with their text still kept, newest first: what the twin can recall. */
    @Query("SELECT * FROM raw_captures WHERE rawText IS NOT NULL AND occurredAt >= :from ORDER BY occurredAt DESC LIMIT :limit")
    suspend fun recentWithText(from: Long, limit: Int): List<RawCaptureEntity>

    @Query("DELETE FROM raw_captures")
    suspend fun deleteAll()

    /** Every recording a capture points at: the dialer's own files, not copies. */
    @Query("SELECT audioPath FROM raw_captures WHERE audioPath IS NOT NULL")
    suspend fun audioPaths(): List<String>
}

data class CaptureStateCount(val state: CaptureState, val count: Int)

@Dao
interface ReviewItemDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: ReviewItemEntity)

    @Query("SELECT * FROM review_items WHERE state = 'PENDING' ORDER BY createdAt DESC")
    fun observePending(): Flow<List<ReviewItemEntity>>

    @Query("SELECT COUNT(*) FROM review_items WHERE state = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT * FROM review_items WHERE id = :id")
    suspend fun byId(id: String): ReviewItemEntity?

    @Query("UPDATE review_items SET state = :state WHERE id = :id")
    suspend fun setState(id: String, state: ReviewState)

    /**
     * Other waiting copies of the same maybe - same message, same title -
     * settled with it (v1.43). The accept loop up to 1.42 left several behind.
     */
    @Query(
        "UPDATE review_items SET state = 'ACCEPTED' WHERE state = 'PENDING' AND id != :id " +
            "AND sourceRef = :sourceRef AND LOWER(title) = LOWER(:title)",
    )
    suspend fun settleCopies(id: String, sourceRef: String, title: String)

    /** Waiting maybes at or above a confidence (v1.43: the auto-create bar). */
    @Query("SELECT * FROM review_items WHERE state = 'PENDING' AND confidence IS NOT NULL AND confidence >= :atLeast ORDER BY createdAt")
    suspend fun pendingAtLeast(atLeast: Double): List<ReviewItemEntity>

    @Query("DELETE FROM review_items WHERE state != 'PENDING' AND createdAt < :before")
    suspend fun purgeResolved(before: Long)

    /**
     * Candidates nobody answered.
     *
     * Dismissed rather than deleted, and counted first so the log can say how
     * many. A pending item had no expiry at all before this, so the inbox only
     * ever grew - and a badge showing a number nobody is going to act on is a
     * badge people stop reading.
     */
    @Query("SELECT COUNT(*) FROM review_items WHERE state = 'PENDING' AND createdAt < :before")
    suspend fun countPendingOlderThan(before: Long): Int

    @Query("UPDATE review_items SET state = 'DISMISSED' WHERE state = 'PENDING' AND createdAt < :before")
    suspend fun expirePending(before: Long)

    /** What the "Dismissed" tab shows, so an auto-dismissal is recoverable. */
    @Query("SELECT * FROM review_items WHERE state = 'DISMISSED' ORDER BY createdAt DESC LIMIT :limit")
    fun observeDismissed(limit: Int): Flow<List<ReviewItemEntity>>

    /** Every review item since [since], in any state. For the capture metrics. */
    @Query("SELECT * FROM review_items WHERE createdAt >= :since")
    suspend fun since(since: Long): List<ReviewItemEntity>

    @Query("SELECT * FROM review_items WHERE rawCaptureId = :rawCaptureId")
    suspend fun byRawCapture(rawCaptureId: String): List<ReviewItemEntity>

    /** The test bench must not leave its samples in the review inbox. */
    @Query("DELETE FROM review_items WHERE rawCaptureId = :rawCaptureId")
    suspend fun deleteByRawCapture(rawCaptureId: String)

    @Query("DELETE FROM review_items")
    suspend fun deleteAll()
}

@Dao
interface CallRecordDao {

    @Upsert
    suspend fun upsert(record: CallRecordEntity)

    @Query("SELECT * FROM call_records WHERE id = :id")
    suspend fun byId(id: String): CallRecordEntity?

    @Query("SELECT * FROM call_records WHERE callLogId = :callLogId LIMIT 1")
    suspend fun byCallLogId(callLogId: Long): CallRecordEntity?

    @Query("SELECT * FROM call_records ORDER BY startTime DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<CallRecordEntity>>

    @Query("SELECT * FROM call_records ORDER BY startTime DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<CallRecordEntity>

    /** The call a capture belongs to (v1.38). */
    @Query("SELECT * FROM call_records WHERE rawCaptureId = :rawCaptureId LIMIT 1")
    suspend fun byRawCaptureId(rawCaptureId: String): CallRecordEntity?

    /** Calls between two times that have a summary, newest first (v1.38). */
    @Query("SELECT * FROM call_records WHERE summary IS NOT NULL AND startTime >= :from AND startTime < :to ORDER BY startTime DESC LIMIT :limit")
    suspend fun summarizedBetween(from: Long, to: Long, limit: Int): List<CallRecordEntity>

    /**
     * Failure mode 4: `durationSeconds >= :minDuration` is FALSE for NULL in
     * SQL, so every call with an unknown duration was silently skipped. The
     * NULL branch is explicit and unit-tested.
     */
    @Query(
        """
        SELECT * FROM call_records
        WHERE state = :state
          AND (durationSeconds IS NULL OR durationSeconds >= :minDuration)
        ORDER BY startTime ASC
        """,
    )
    suspend fun pendingWithMinDuration(state: CallState, minDuration: Long): List<CallRecordEntity>

    @Query("SELECT * FROM call_records WHERE state = :state ORDER BY startTime ASC")
    suspend fun byState(state: CallState): List<CallRecordEntity>

    @Query("SELECT MAX(startTime) FROM call_records")
    suspend fun latestStartTime(): Long?

    @Query("UPDATE call_records SET state = :state, updatedAt = :now WHERE id = :id")
    suspend fun setState(id: String, state: CallState, now: Long)

    @Query("DELETE FROM call_records")
    suspend fun deleteAll()
}

@Dao
interface FingerprintDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(fingerprint: FingerprintEntity): Long

    @Query("SELECT COUNT(*) FROM fingerprints WHERE hash = :hash AND seenAt > :after")
    suspend fun seenSince(hash: String, after: Long): Int

    @Query("DELETE FROM fingerprints WHERE seenAt < :before")
    suspend fun purgeOlderThan(before: Long)

    /**
     * Used by the self-test, which must be repeatable.
     *
     * Without this the synthetic message's fingerprint outlived the test that
     * created it, so the second run was rejected as a duplicate before any
     * model was called - the diagnostic reported the pipeline broken when what
     * was broken was the diagnostic.
     */
    @Query("DELETE FROM fingerprints WHERE hash = :hash")
    suspend fun deleteByHash(hash: String)

    @Query("DELETE FROM fingerprints")
    suspend fun deleteAll()
}

@Dao
interface ActivityLogDao {

    @Insert
    suspend fun insert(entry: ActivityLogEntity)

    /** Spec 6.2: keep the newest 500, trim on insert. */
    @Query("DELETE FROM activity_log WHERE id NOT IN (SELECT id FROM activity_log ORDER BY id DESC LIMIT :keep)")
    suspend fun trimTo(keep: Int)

    /**
     * Spec 6.3, the half that was missing.
     *
     * Log entries carry excerpts of the messages they describe, so the cap on
     * COUNT was not enough: on a quiet phone the newest 2000 entries can reach
     * back months, and the retention screen promises message text is gone
     * after the chosen number of days. This makes that true of the log too.
     */
    @Query("DELETE FROM activity_log WHERE timestamp < :before")
    suspend fun purgeOlderThan(before: Long)

    @Query("SELECT * FROM activity_log ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_log ORDER BY id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<ActivityLogEntity>

    @Query("DELETE FROM activity_log")
    suspend fun deleteAll()
}

@Dao
interface ProjectDao {

    @Upsert
    suspend fun upsert(project: ProjectEntity)

    @Query("SELECT * FROM projects ORDER BY sortOrder ASC, name ASC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects ORDER BY sortOrder ASC, name ASC")
    suspend fun all(): List<ProjectEntity>

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface TagDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(tag: TagEntity)

    @Query("SELECT * FROM tags ORDER BY name ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("DELETE FROM tags WHERE name = :name")
    suspend fun delete(name: String)
}

@Dao
interface SeenPackageDao {

    @Query(
        """
        INSERT INTO seen_packages (packageName, label, firstSeenAt, lastSeenAt, notificationCount)
        VALUES (:packageName, :label, :now, :now, 1)
        ON CONFLICT(packageName) DO UPDATE SET
            lastSeenAt = :now,
            notificationCount = notificationCount + 1,
            label = COALESCE(:label, label)
        """,
    )
    suspend fun record(packageName: String, label: String?, now: Long)

    @Query("SELECT * FROM seen_packages ORDER BY notificationCount DESC, packageName ASC")
    fun observeAll(): Flow<List<SeenPackageEntity>>

    /** When [packageName] last posted any notification; null when never (v1.37.1). */
    @Query("SELECT MAX(lastSeenAt) FROM seen_packages WHERE packageName IN (:packageName)")
    suspend fun lastSeen(packageName: List<String>): Long?

    @Query("DELETE FROM seen_packages")
    suspend fun deleteAll()
}

@Dao
interface InferenceCallDao {

    @Insert
    suspend fun insert(call: InferenceCallEntity): Long

    /** Kept small: each row can hold several kilobytes of prompt and reply. */
    @Query("DELETE FROM inference_calls WHERE id NOT IN (SELECT id FROM inference_calls ORDER BY id DESC LIMIT :keep)")
    suspend fun trimTo(keep: Int)

    /**
     * These rows hold the prompt and the reply verbatim, which means they hold
     * the message text. Same reasoning as the activity log: a count cap alone
     * lets them outlive the retention window the user chose.
     */
    @Query("DELETE FROM inference_calls WHERE startedAt < :before")
    suspend fun purgeOlderThan(before: Long)

    @Query("SELECT * FROM inference_calls ORDER BY id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<InferenceCallEntity>>

    @Query("SELECT * FROM inference_calls ORDER BY id DESC LIMIT :limit")
    suspend fun recent(limit: Int): List<InferenceCallEntity>

    @Query("SELECT * FROM inference_calls WHERE rawCaptureId = :rawCaptureId ORDER BY id ASC")
    suspend fun forCapture(rawCaptureId: String): List<InferenceCallEntity>

    @Query("SELECT COUNT(*) FROM inference_calls WHERE ok = 0 AND startedAt > :since")
    suspend fun failuresSince(since: Long): Int

    @Query("SELECT COUNT(*) FROM inference_calls")
    suspend fun total(): Int

    @Query("DELETE FROM inference_calls")
    suspend fun deleteAll()
}
