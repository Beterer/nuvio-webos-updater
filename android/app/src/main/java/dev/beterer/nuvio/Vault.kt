package dev.beterer.nuvio

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties.*
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.MGF1ParameterSpec
import javax.crypto.*
import javax.crypto.spec.*

fun decode(s:String):ByteArray = Base64.decode(s, Base64.DEFAULT)
fun encode(b:ByteArray):String = Base64.encodeToString(b, Base64.NO_WRAP)
class Problem(val reason:String):Exception()
fun ensure(ok:Boolean, message:String) { if(!ok) throw Problem(message) }

class Vault(private val ctx:Context) {
    private val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val external get() = requireNotNull(ctx.getExternalFilesDir(null))
    private val pairing get() = File(ctx.noBackupFilesDir,"tv.bin")
    val paired get() = pairing.exists()
    private fun key():SecretKey {
        (store.getKey("settings-v1",null) as? SecretKey)?.let {return it}
        return KeyGenerator.getInstance(KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("settings-v1",PURPOSE_ENCRYPT or PURPOSE_DECRYPT)
                .setKeySize(256).setBlockModes(BLOCK_MODE_GCM).setEncryptionPaddings(ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun open(f:File, purpose:String):ByteArray {
        val b=f.readBytes()
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,b,0,12))
            updateAAD(purpose.toByteArray())
            doFinal(b,12,b.size-12)
        }
    }
    private fun save(f:File, purpose:String, data:ByteArray) {
        val tmp=File(f.parentFile,f.name+".tmp")
        val b=Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.ENCRYPT_MODE,key())
            updateAAD(purpose.toByteArray())
            iv+doFinal(data)
        }
        tmp.outputStream().use {it.write(b); it.fd.sync()}
        ensure(open(tmp,purpose).contentEquals(data) && tmp.renameTo(f),"Encrypted storage check failed")
    }
    fun backup(version:String, data:JSONObject) {
        val dir=File(ctx.noBackupFilesDir,"snapshots").apply {mkdirs()}
        save(File(dir,"$version-${System.currentTimeMillis()}.bin"),"preferences",data.toString().toByteArray())
    }
    fun credentials() = JSONObject(String(open(pairing,"pairing")))
    fun prepare() {
        if(paired)return
        val alias="usb-import"
        if(!store.containsAlias(alias)) KeyPairGenerator.getInstance(KEY_ALGORITHM_RSA,"AndroidKeyStore").apply {
            initialize(KeyGenParameterSpec.Builder(alias,PURPOSE_DECRYPT).setKeySize(2048)
                .setDigests(DIGEST_SHA256).setMgf1Digests(DIGEST_SHA256).setEncryptionPaddings(ENCRYPTION_PADDING_RSA_OAEP).build())
        }.generateKeyPair()
        File(external,"import.pub").writeText(encode(store.getCertificate(alias).publicKey.encoded))
    }
    fun importIfPresent():Boolean {
        val file=File(external,"pair.enc")
        if(paired || !file.isFile) return false
        val b=file.readBytes()
        val secret=Cipher.getInstance("RSA/ECB/OAEPPadding").run {
            init(Cipher.DECRYPT_MODE,store.getKey("usb-import",null),
                OAEPParameterSpec("SHA-256","MGF1",MGF1ParameterSpec.SHA256,PSource.PSpecified.DEFAULT))
            doFinal(b,0,256)
        }
        val raw=Cipher.getInstance("AES/GCM/NoPadding").run {
            init(Cipher.DECRYPT_MODE,SecretKeySpec(secret,"AES"),GCMParameterSpec(128,b,256,12))
            doFinal(b,268,b.size-268)
        }
        val config=JSONObject(String(raw))
        ensure(config.getString("host").matches(Regex("[0-9.]+")),"Invalid TV address")
        save(pairing,"pairing",raw)
        store.deleteEntry("usb-import")
        file.delete()
        File(external,"import.pub").delete()
        return true
    }
}
