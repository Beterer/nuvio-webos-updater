package dev.beterer.nuvio

import android.app.*
import android.content.*
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.*
import android.widget.*
import java.text.DateFormat
import java.util.Date

class MainActivity:Activity() {
    private val mint=Color.rgb(101,228,190)
    private val white=Color.rgb(240,246,250)
    private val muted=Color.rgb(170,189,205)
    private val dark=Color.rgb(13,20,29)
    private fun dp(i:Int)=(i*resources.displayMetrics.density).toInt()
    private fun shape(color:Int,r:Int)=GradientDrawable().apply { setColor(color);cornerRadius=dp(r).toFloat() }
    private lateinit var status:TextView
    private lateinit var versions:TextView
    private lateinit var whenChecked:TextView
    private lateinit var action:Button
    private lateinit var backup:TextView
    private lateinit var backupButton:Button
    private lateinit var result:TextView
    private lateinit var vault:Vault
    private val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->render()}
    private fun LinearLayout.line(label:String,size:Int=16,col:Int=white,bold:Boolean=false,top:Int=8):TextView {
        return TextView(context).also {
            it.text=label
            it.textSize=size.toFloat()
            it.setTextColor(col)
            if(bold) it.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            it.setPadding(0,dp(top),0,0)
            addView(it)
        }
    }
    private fun LinearLayout.card()=LinearLayout(context).also {
        it.orientation=LinearLayout.VERTICAL
        it.background=shape(Color.rgb(25,36,49),22)
        it.setPadding(dp(20),dp(15),dp(20),dp(20))
        addView(it,LinearLayout.LayoutParams(-1,-2).apply{topMargin=dp(18)})
    }
    private fun LinearLayout.button(label:String,primary:Boolean=false,onTap:()->Unit)=Button(context).also {
        it.text=label
        it.isAllCaps=false
        it.setTextColor(if(primary)dark else mint)
        it.background=shape(if(primary)mint else Color.rgb(32,54,62),26)
        it.setOnClickListener{onTap()}
        addView(it,LinearLayout.LayoutParams(-1,dp(52)).apply{topMargin=dp(16)})
    }
    private fun LinearLayout.toggle(key:String,label:String) {
        addView(Switch(context).apply {
            text=label
            textSize=17f
            minHeight=dp(52)
            setTextColor(white)
            isChecked=prefs.getBoolean(key,true)
            thumbTintList=android.content.res.ColorStateList.valueOf(mint)
            setOnCheckedChangeListener {_,on->
                prefs.edit().putBoolean(key,on).apply()
                if(vault.paired) {
                    if(key=="enabled") schedule(applicationContext)
                    maintainRetry(applicationContext)
                }
            }
        })
    }
    private fun date(key:String):String {
        val t=prefs.getLong(key,0)
        return if(t==0L)"Never" else DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT).format(Date(t))
    }
    private fun ready():String? {
        val tag=prefs.getString("latest","")!!
        val old=prefs.getString("installed","")!!
        return if(validTag(tag)&&validTag(old)&&newer(tag,old))tag else null
    }
    private fun render(){
        val paired=vault.paired
        status.text=if(!paired)"USB setup" else prefs.getString("status","Checking…")
        versions.text=if(paired)"Installed  ${prefs.getString("installed","—")}     /     Latest  ${prefs.getString("latest","—")}" else "Connect to the PC paired with your TV."
        whenChecked.text=if(paired)"Last TV check   "+date("last") else "Use the pairing tool, then reopen this app."
        action.text=if(!paired)"Check for pairing" else ready()?.let {"Install $it"}?:"Check now"
        action.isEnabled=!busy.get()
        backupButton.isEnabled=paired&&!busy.get()
        backup.text=if(prefs.contains("backup"))"${prefs.getInt("groups",0)} groups   ·   "+date("backup") else "No backup yet. Open Nuvio first."
        result.text=(if(prefs.getBoolean("hold",false))"Automatic installs paused. Check the TV, then tap here to resume. " else "")+prefs.getString("lastResult","")
        result.visibility=if(result.text.isEmpty())View.GONE else View.VISIBLE
    }
    private fun check(approve:String?=null,copy:Boolean=false){
        action.isEnabled=false
        backupButton.isEnabled=false
        val ctx=applicationContext
        worker.execute {
            try {
                vault.prepare()
                val imported=vault.importIfPresent()
                if(vault.paired){
                    if(imported || (ctx.prefs.getBoolean("enabled",true) &&
                        ctx.getSystemService(android.app.job.JobScheduler::class.java).getPendingJob(JOB)==null))schedule(ctx)
                    Runner(ctx).check(approve,copy)
                }
            } catch(_:Exception){ctx.prefs.edit().putString("status","Setup failed. Check USB pairing.").apply()}
            runOnUiThread { if(!isDestroyed)render() }
        }
    }
    override fun onNewIntent(intent:Intent){super.onNewIntent(intent);if(!vault.paired)check()}
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        vault=Vault(applicationContext)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel(CHANNEL,"TV updates",NotificationManager.IMPORTANCE_DEFAULT))
        val scroll=ScrollView(this).apply {
            setBackgroundColor(dark)
            setOnApplyWindowInsetsListener {v,insets->
                val sys=insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(sys.left,sys.top,sys.right,sys.bottom)
                insets
            }
        }
        val body=LinearLayout(this).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(dp(22),dp(18),dp(22),dp(30))
        }
        scroll.addView(body)
        setContentView(scroll)
        with(body){
            line("LG   /   webOS",14,mint,true)
            line("Nuvio Updater",32,white,true)
            with(card()){
                status=line("",23,mint,true)
                versions=line("",15,white,false,16)
                whenChecked=line("",14,muted)
                action=button("",true){
                    val tag=ready()
                    if(tag==null)check()
                    else AlertDialog.Builder(context).setTitle("Install Nuvio $tag?")
                        .setMessage("Close Nuvio first. The update will open the player on your TV.")
                        .setPositiveButton("Install"){_,_->check(tag)}.setNegativeButton("Cancel",null).show()
                }
                result=line("",14,muted)
                result.setOnClickListener {
                    if(prefs.getBoolean("hold",false)) AlertDialog.Builder(context)
                        .setMessage("Have you checked the player and settings? Resume automatic installs?")
                        .setPositiveButton("Resume"){_,_->prefs.edit().putBoolean("hold",false).remove("lastResult").apply();check()}
                        .setNegativeButton("Cancel",null).show()
                }
            }
            with(card()){
                toggle("enabled","Check on Wi-Fi")
                line("About every 3 hours. Pending updates retry sooner. Android can delay checks.",14,muted,false,0)
                toggle("auto","Install automatically")
                line("Skips running TV apps reported by webOS. An update can interrupt HDMI or built-in apps.",14,muted,false,0)
            }
            with(card()){
                line("Encrypted settings",18,white,true)
                backup=line("",14,muted)
                backupButton=button("Back up now"){check(copy=true)}
            }
        }
        render()
        if(!vault.paired || !prefs.contains("last"))check()
    }
    override fun onStart(){super.onStart();prefs.registerOnSharedPreferenceChangeListener(listener);render()}
    override fun onStop(){prefs.unregisterOnSharedPreferenceChangeListener(listener);super.onStop()}
}
