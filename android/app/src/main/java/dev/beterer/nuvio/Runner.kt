package dev.beterer.nuvio

import android.app.*
import android.app.job.*
import android.content.*
import android.net.*
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

const val CHANNEL="updates"
const val JOB=2961
const val RETRY=2962
const val RETRY_DELAY=30*60*1000L
val worker=Executors.newSingleThreadExecutor()
val busy=AtomicBoolean(false)
val Context.prefs get()=getSharedPreferences("state",Context.MODE_PRIVATE)

private fun wifi() = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()

private fun pending(c:Context):Boolean = with(c.prefs) {
    retryNeeded(getString("latest","").orEmpty(),getString("installed","").orEmpty(),
        getBoolean("enabled",true),getBoolean("auto",true),getBoolean("hold",false))
}

fun maintainRetry(c:Context) {
    val js=c.getSystemService(JobScheduler::class.java)
    if(!pending(c)) {
        js.cancel(RETRY)
    } else if(js.getPendingJob(RETRY)==null) {
        js.schedule(JobInfo.Builder(RETRY,ComponentName(c,UpdateJob::class.java))
            .setRequiredNetwork(wifi()).setMinimumLatency(RETRY_DELAY)
            .setBackoffCriteria(RETRY_DELAY,JobInfo.BACKOFF_POLICY_LINEAR)
            .setPersisted(true).build())
    }
}

fun schedule(c:Context) {
    val js=c.getSystemService(JobScheduler::class.java)
    if(!c.prefs.getBoolean("enabled",true)){js.cancel(JOB);js.cancel(RETRY);return}
    val network=wifi()
    val result=js.schedule(JobInfo.Builder(JOB,ComponentName(c,UpdateJob::class.java))
        .setRequiredNetwork(network).setPeriodic(3*60*60*1000L).setPersisted(true).build())
    ensure(result==JobScheduler.RESULT_SUCCESS,"Android could not schedule checks")
}

class UpdateJob:JobService() {
    private val tasks=java.util.concurrent.ConcurrentHashMap<Int,java.util.concurrent.Future<*>>()
    override fun onStartJob(params:JobParameters):Boolean {
        val task=java.util.concurrent.FutureTask<Unit> {
            try {
                if(prefs.getBoolean("enabled",true) && (params.jobId!=RETRY || pending(this)))
                    Runner(this).check(retrying=params.jobId==RETRY)
            } finally {
                if(tasks.remove(params.jobId)!=null) jobFinished(params,params.jobId==RETRY && pending(this))
            }
        }
        tasks[params.jobId]=task
        worker.execute(task)
        return true
    }
    override fun onStopJob(params:JobParameters):Boolean { tasks.remove(params.jobId)?.cancel(true); return true }
}

data class Release(val tag:String,val url:String,val digest:String,val bytes:Long)
fun latest():Release {
    val request=Request.Builder().url("https://api.github.com/repos/NuvioMedia/NuvioTVSmart/releases/latest")
        .header("User-Agent","NuvioTV-Updater-Android").build()
    val obj=http.newCall(request).execute().use {
        ensure(it.isSuccessful,"GitHub unavailable. Will retry.")
        JSONObject(it.body!!.string())
    }
    val tag=obj.getString("tag_name")
    ensure(validTag(tag) && !obj.getBoolean("draft") && !obj.getBoolean("prerelease"),"Invalid stable release")
    val name="NuvioTV-webOS-$tag.ipk"
    val assets=obj.getJSONArray("assets")
    val asset=(0 until assets.length()).map{assets.getJSONObject(it)}.singleOrNull{ it.getString("name")==name }
    ensure(asset!=null,"Missing full-HD package")
    val url="https://github.com/NuvioMedia/NuvioTVSmart/releases/download/$tag/$name"
    val digest=asset!!.optString("digest")
    val size=asset.getLong("size")
    ensure(asset.getString("browser_download_url")==url && validDigest(digest) && size in 1..67108864L,"Unverified release")
    return Release(tag,url,digest,size)
}
fun Release.download(f:File) {
    http.newCall(Request.Builder().url(url).build()).execute().use { r->
        ensure(r.isSuccessful && r.request.url.isHttps,"Package download failed")
        r.body!!.byteStream().use {input-> f.outputStream().use {out->
            val buf=ByteArray(65536)
            var count=0L
            while(true) {
                val n=input.read(buf)
                if(n<0)break
                count+=n
                ensure(count<=bytes,"Unexpected package size")
                out.write(buf,0,n)
            }
        }}
    }
    ensure(f.length()==bytes && f.inputStream().use {hash(it)}==digest,"Package checksum failed")
}

class Runner(val c:Context) {
    private val p=c.prefs
    private val notifications=c.getSystemService(NotificationManager::class.java)
    private fun notifyUser(title:String,detail:String) {
        val link=PendingIntent.getActivity(c,0,Intent(c,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE)
        val n=Notification.Builder(c,CHANNEL).setSmallIcon(R.drawable.icon).setContentTitle(title)
            .setContentText(detail).setStyle(Notification.BigTextStyle().bigText(detail))
            .setContentIntent(link).setAutoCancel(true).build()
        runCatching {notifications.notify(1,n)}
    }
    private fun status(text:String) { p.edit().putString("status",text).apply() }
    private fun snapshot(tv:Tv,vault:Vault,version:String):JSONObject {
        status("Checking player preferences…")
        val before=tv.snapshot()
        val values=before.getJSONObject("values")
        ensure(before.optBoolean("signedIn") && !before.isNull("profile") && values.has("playerSettings"),"Select a signed-in Nuvio profile")
        vault.backup(version,before)
        p.edit().putInt("groups",values.length()).putLong("backup",System.currentTimeMillis()).apply()
        return before
    }
    fun check(approve:String?=null,backupOnly:Boolean=false,retrying:Boolean=false) {
        if(!busy.compareAndSet(false,true))return
        var stage="Checking connection"
        var installing=false
        val file=File(c.cacheDir,"release.ipk")
        try {
            val vault=Vault(c)
            ensure(vault.paired,"Waiting for USB pairing")
            val network=c.getSystemService(ConnectivityManager::class.java)
            ensure(network.getNetworkCapabilities(network.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)==true,"Waiting for Wi-Fi")
            stage="Checking GitHub"
            status("Checking stable releases…")
            val release=latest()
            p.edit().putString("latest",release.tag).apply()
            stage="Connecting to TV"
            status("Connecting to your TV…")
            Tv(vault.credentials()).use {tv->
                stage="Reading Nuvio version"
                val installed=tv.version()
                ensure(validTag(installed),"Unsupported installed version")
                p.edit().putString("installed",installed).putLong("last",System.currentTimeMillis()).apply()
                if(backupOnly){
                    ensure(APP in tv.apps(),"Open Nuvio on the TV first")
                    snapshot(tv,vault,installed)
                    status("Encrypted backup verified")
                    return
                }
                if(!newer(release.tag,installed)){
                    status(if(p.getBoolean("hold",false)) "Check the last update" else "Up to date")
                    return
                }
                val manual=approve==release.tag
                val paused=p.getBoolean("hold",false)
                if(!manual && (!p.getBoolean("auto",true)||paused||approve!=null)){
                    status("Update available")
                    if(p.getString("notified","")!=release.tag){
                        notifyUser("Nuvio "+release.tag+" is ready","Tap to review the update on your phone.")
                        p.edit().putString("notified",release.tag).apply()
                    }
                    return
                }
                ensure(tv.apps().isEmpty(),"Waiting for TV apps to close")
                stage="Downloading package"
                status("Verifying Nuvio "+release.tag+"…")
                release.download(file)
                ensure(tv.apps().isEmpty() && tv.version()==installed,"TV state changed. Will retry.")
                ensure(!Thread.currentThread().isInterrupted,"Check cancelled")
                installing=true
                ensure(p.edit().putBoolean("hold",true).commit(),"Could not save update state")
                stage="Opening Nuvio for backup"
                status("Opening Nuvio for backup…")
                tv.launch()
                stage="Backing up preferences"
                val before=snapshot(tv,vault,installed)
                ensure(!before.optBoolean("playing") && tv.apps()==listOf(APP) && tv.version()==installed,"Playback or TV state changed")
                ensure(!Thread.currentThread().isInterrupted,"Check cancelled")
                stage="Installing update"
                ensure(manual || (p.getBoolean("auto",true) && p.getBoolean("enabled",true)), "Update paused")
                status("Installing Nuvio "+release.tag+"…")
                tv.stopPlayer()
                tv.install(file,release.digest)
                ensure(tv.version()==release.tag,"Installation not verified")
                p.edit().putString("installed",release.tag).apply()
                stage="Verifying update"
                tv.launch()
                val after=tv.snapshot()
                val old=before.getJSONObject("values")
                val now=after.getJSONObject("values")
                val missing=groups.count{old.has(it)&&!now.has(it)}
                val changed=groups.count{old.has(it)&&now.has(it)&&old.optString(it)!=now.optString(it)}
                ensure(after.optBoolean("signedIn") && before.get("profile")==after.opt("profile") && missing==0,
                    "Check sign-in and settings. Backup retained.")
                if(!manual && !after.optBoolean("playing") && tv.apps()==listOf(APP)) tv.stopPlayer()
                val summary="Updated to ${release.tag} · $missing missing, $changed changed"
                p.edit().putBoolean("hold",false).putString("lastResult",summary).apply()
                status(summary)
                notifyUser("Nuvio updated",summary)
            }
        } catch(e:Exception) {
            val msg=(e as? Problem)?.reason ?: "$stage failed (${e.javaClass.simpleName})"
            status(msg)
            if(installing){
                p.edit().putString("lastResult",msg).apply()
                notifyUser("Nuvio needs attention",msg)
            }
        } finally {
            file.delete()
            busy.set(false)
            if(!retrying) maintainRetry(c)
            p.edit().putLong("attempt",System.currentTimeMillis()).apply()
        }
    }
}
