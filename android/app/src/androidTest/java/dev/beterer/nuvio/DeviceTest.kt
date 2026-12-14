package dev.beterer.nuvio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue

class DeviceTest {
    // Opt in from adb only. No installation, app launch or logout.
    @Test fun connectedPlayer() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live")=="yes")
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val vault=Vault(ctx)
        assertTrue(vault.paired)
        val stable=latest()
        val tmp=java.io.File.createTempFile("verified", ".ipk",ctx.cacheDir)
        try { stable.download(tmp) } finally {tmp.delete()}
        Tv(vault.credentials()).use {tv->
            val current=tv.version()
            assertTrue(validTag(current))
            assertTrue(APP in tv.apps())
            val before=tv.snapshot()
            assertTrue(before.getBoolean("signedIn"))
            assertTrue(before.getJSONObject("values").has("playerSettings"))
            vault.backup(current,before)
        }
    }
    @Test fun verifyJob() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("job")=="yes")
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val p=ctx.prefs
        assertTrue(p.getBoolean("enabled",true) && p.getBoolean("auto",true))
        assertFalse(p.getBoolean("hold",false))
        assertTrue(System.currentTimeMillis()-p.getLong("last",0)<120000)
        assertEquals("Up to date",p.getString("status",""))
        assertEquals(p.getString("latest","-"),p.getString("installed",""))
        val job=ctx.getSystemService(android.app.job.JobScheduler::class.java).getPendingJob(JOB)
        assertTrue(job!=null && job.isPeriodic && job.isPersisted)
    }
    @Test fun startScheduledChecks() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("initialize")=="yes")
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        Runner(ctx).check(backupOnly=true)
        assertEquals("Encrypted backup verified",ctx.prefs.getString("status",""))
        assertTrue(ctx.prefs.getInt("groups",0)>0)
        ctx.getSystemService(android.app.job.JobScheduler::class.java).cancel(JOB)
        schedule(ctx)
        Runner(ctx).check()
        verifyJobAfterSetup(ctx)
    }
    private fun verifyJobAfterSetup(ctx:android.content.Context) {
        assertEquals("Up to date",ctx.prefs.getString("status",""))
        val job=ctx.getSystemService(android.app.job.JobScheduler::class.java).getPendingJob(JOB)
        assertTrue(job!=null && job.isPeriodic && job.isPersisted)
    }
}
