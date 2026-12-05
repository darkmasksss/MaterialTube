package app.materialtube

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.*
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.schabi.newpipe.extractor.NewPipe
import java.util.concurrent.TimeUnit

private const val CHANNEL = "new_videos"
private const val WORK = "new_videos"
private const val MAX_SEEN = 600

object Notifier {
    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<NewVideosWorker>(30, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancel(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}

class NewVideosWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        if (!Notifier.canPost(c)) return Result.success()
        if (NewPipe.getDownloader() == null) NewPipe.init(Dl)
        Local.init(c)
        Avatars.init(c)
        val subs = Local.subs.toList()
        if (subs.isEmpty()) return Result.success()

        val p = c.getSharedPreferences("notify", Context.MODE_PRIVATE)
        val seen = LinkedHashSet(p.list("seen"))
        val seeded = HashSet(p.list("seeded"))
        val fresh = mutableListOf<Pair<Chan, Item>>()
        val gate = Semaphore(4)

        coroutineScope {
            subs.map { ch ->
                async {
                    val items = gate.withPermit { try { Feed.channel(ch.url).take(5) } catch (_: Exception) { null } }
                    if (items != null) synchronized(seen) {
                        if (seeded.add(ch.url)) {
                            items.forEach { seen.add(it.url) }
                        } else {
                            items.filter { it.url !in seen }.forEach { seen.add(it.url); fresh.add(ch to it) }
                        }
                    }
                }
            }.awaitAll()
        }

        while (seen.size > MAX_SEEN) seen.remove(seen.first())
        p.save("seen", seen.toList())
        p.save("seeded", seeded.toList())
        if (fresh.isNotEmpty()) post(c, fresh)
        return Result.success()
    }

    private fun post(c: Context, fresh: List<Pair<Chan, Item>>) {
        val nm = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.notify_channel), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val shown = fresh.take(5)
        shown.forEach { (ch, v) ->
            val intent = Intent(c, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(Uri.parse(v.url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val pi = PendingIntent.getActivity(c, v.url.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val n = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(ch.name)
                .setContentText(v.name)
                .setStyle(NotificationCompat.BigTextStyle().bigText(v.name))
                .setContentIntent(pi).setAutoCancel(true)
                .build()
            try { NotificationManagerCompat.from(c).notify(v.url.hashCode(), n) } catch (_: SecurityException) {}
        }
        val rest = fresh.size - shown.size
        if (rest > 0) {
            val n = NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentTitle(c.getString(R.string.notify_channel))
                .setContentText(c.getString(R.string.notify_more, rest))
                .setAutoCancel(true).build()
            try { NotificationManagerCompat.from(c).notify(1, n) } catch (_: SecurityException) {}
        }
    }
}
