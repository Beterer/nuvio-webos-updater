package dev.beterer.nuvio

import com.jcraft.jsch.*
import okhttp3.*
import org.json.*
import java.io.*
import java.util.concurrent.*
import java.security.MessageDigest

const val APP="space.nuvio.webos"
const val MANAGER="com.webos.applicationManager"
val http=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).callTimeout(90,TimeUnit.SECONDS).build()
val groups=listOf(
  "trackPreferences",
  "streamBadgeSettings",
  "homeCatalogPrefs",
  "continueWatchingPreferences",
  "playerSettings",
  "installedAddonDisplayNames",
  "layoutPreferences",
  "debridSettings",
  "installedAddonUrls",
  "tmdbSettings",
  "rememberLastProfile",
  "animeSkipSettings",
  "ambientModeSettings",
  "streamPreferences",
  "installedAddonEnabledStates",
  "mdbListSettings",
  "themeSettings",
  "torrentSettings",
  "traktSettings",
  "experienceMode",
  "mediaServerConnections",
  "trailerSettings",
  "pluginSettings",
  "subtitleSettings",
  "calendarPreferences",
)

class Tv(config:JSONObject):Closeable {
    private val session:Session
    init {
        val host=config.getString("host")
        val client=JSch()
        client.setKnownHosts("[$host]:9922 ssh-rsa ${config.getString("pin")}\n".byteInputStream())
        client.addIdentity("paired-tv",decode(config.getString("key")),null,config.getString("phrase").toByteArray())
        session=client.getSession("prisoner",host,9922)
        session.setConfig("StrictHostKeyChecking","yes")
        session.setConfig("PreferredAuthentications","publickey")
        session.setConfig("server_host_key","rsa-sha2-512,rsa-sha2-256,ssh-rsa")
        session.setConfig("PubkeyAcceptedAlgorithms","rsa-sha2-512,rsa-sha2-256,ssh-rsa")
        session.timeout=30000
        try { session.connect(9000) } catch (e:JSchException) {
            session.disconnect()
            val msg=e.message.orEmpty()
            throw Problem(when {
                msg.contains("HostKey",true)||msg.contains("host key",true)->"TV identity changed. Check pairing."
                msg.contains("auth",true)->"TV pairing expired. Pair again."
                msg.contains("algorithm",true)->"TV connection incompatible"
                else->"TV unavailable. Check home Wi-Fi and Developer Mode."
            })
        }
    }
    override fun close()=session.disconnect()
    private fun <T> run(command:String,task:(BufferedReader)->T):T {
        val channel=session.openChannel("exec") as ChannelExec
        try {
            channel.setCommand(command)
            val stream=channel.inputStream
            channel.connect(8000)
            return stream.bufferedReader().use(task)
        } finally {channel.disconnect()}
    }
    private fun call(method:String, params:String="{}"):JSONObject {
        val response=run("/usr/bin/luna-send-pub -n 1 luna://$MANAGER/$method '$params'"){JSONObject(it.readText())}
        ensure(response.optBoolean("returnValue"),"TV declined $method")
        return response
    }
    fun version():String {
        val info=run("cat /media/developer/apps/usr/palm/applications/$APP/appinfo.json"){JSONObject(it.readText())}
        ensure(info.getString("id")==APP && info.getString("resolution")=="1920x1080","Expected Nuvio Full HD")
        return info.getString("version")
    }
    fun apps():List<String> {
        val list=call("dev/running", """{"subscribe":false}""").getJSONArray("running")
        return (0 until list.length()).map {list.getJSONObject(it).getString("id")}
    }
    fun launch() {
        call("launch", """{"id":"$APP","params":{},"subscribe":false}""")
        Thread.sleep(8000)
        ensure(APP in apps(),"Player launch not verified")
    }
    fun stopPlayer() {
        call("dev/closeByAppId", """{"id":"$APP","params":{},"subscribe":false}""")
        Thread.sleep(1700)
        ensure(apps().isEmpty(),"TV still busy")
    }
    fun snapshot():JSONObject {
        val port=session.setPortForwardingL("127.0.0.1",0,"127.0.0.1",9998)
        try {
            val root="127.0.0.1:$port"
            val pages=http.newCall(Request.Builder().url("http://$root/json").build()).execute().use {
                JSONArray(it.body!!.string())
            }
            val page=(0 until pages.length()).map{pages.getJSONObject(it)}.singleOrNull{
                it.optString("url").startsWith("file:///media/developer/apps/usr/palm/applications/$APP/")
            } ?: throw Problem("Open Nuvio and select a profile")
            val path=java.net.URI(page.getString("webSocketDebuggerUrl")).rawPath
            val result=CompletableFuture<JSONObject>()
            val code="""(()=>{
                const s=localStorage,values={};
                for(const k of ${JSONArray(groups)})if(s.getItem(k)!==null)values[k]=s.getItem(k);
                return {profile:s.getItem("activeProfileId"),signedIn:!!s.getItem("access_token")&&s.getItem("is_anonymous_session")!=="1",
                    playing:Array.from(document.querySelectorAll("video,audio")).some(v=>!v.paused&&!v.ended),values};
            })()"""
            val socket=http.newWebSocket(Request.Builder().url("ws://$root$path").build(),object:WebSocketListener(){
                override fun onOpen(webSocket:WebSocket,response:Response) {
                    webSocket.send(JSONObject().put("id",1).put("method","Runtime.evaluate").put("params",
                        JSONObject().put("expression",code).put("returnByValue",true)).toString())
                }
                override fun onMessage(webSocket:WebSocket,text:String) {
                    runCatching {
                        val response=JSONObject(text)
                        if(response.optInt("id")==1) result.complete(response.getJSONObject("result").getJSONObject("result").getJSONObject("value"))
                    }.onFailure {result.completeExceptionally(it)}
                }
                override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?) {result.completeExceptionally(t)}
            })
            try {return result.get(12,TimeUnit.SECONDS)} finally {socket.cancel()}
        } finally {session.delPortForwardingL("127.0.0.1",port)}
    }
    fun install(file:File, digest:String, expectedRunning:List<String> = emptyList()) {
        run("/usr/bin/test -d /media/developer/temp || /bin/mkdir -p /media/developer/temp"){it.readText()}
        val remote="/media/developer/temp/nuvio-${java.util.UUID.randomUUID()}.ipk"
        val files=session.openChannel("sftp") as ChannelSftp
        try {
            files.connect(8000)
            file.inputStream().use { files.put(it,remote) }
            val verified=files.get(remote).use {hash(it)}
            ensure(verified==digest,"TV copy failed integrity check")
            ensure(apps()==expectedRunning,"TV became busy")
            val args="""{"id":"com.ares.defaultName","ipkUrl":"$remote","subscribe":true}"""
            run("/usr/bin/luna-send-pub -i luna://com.webos.appInstallService/dev/install '$args'"){reader->
                var success=false
                while(true) {
                    val line=reader.readLine() ?: break
                    if(line.isBlank())continue
                    val response=JSONObject(line)
                    val state=response.optJSONObject("details")?.optString("state").orEmpty()
                    ensure(response.optBoolean("returnValue",true) && !state.contains("FAILED",true),"TV rejected installation")
                    if(state.equals("installed",true)||state.startsWith("SUCCESS",true)){success=true;break}
                }
                ensure(success,"Install status unknown. Check TV.")
            }
        } finally {runCatching { files.rm(remote) };files.disconnect()}
    }
}
fun hash(input:InputStream):String {
    val digest=MessageDigest.getInstance("SHA-256")
    val buf=ByteArray(65536)
    while(true){val n=input.read(buf);if(n<0)break;digest.update(buf,0,n)}
    return "sha256:"+digest.digest().joinToString(""){"%02x".format(it)}
}
