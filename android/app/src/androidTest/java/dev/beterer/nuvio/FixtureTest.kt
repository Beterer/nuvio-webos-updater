package dev.beterer.nuvio

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Test
import org.junit.Assume.assumeTrue

class FixtureTest {
    @Test fun installDisposable() {
        val registry=InstrumentationRegistry.getInstrumentation()
        val version=InstrumentationRegistry.getArguments().getString("fixture")
        assumeTrue(version=="1.0.0"||version=="1.0.1")
        val ctx=registry.targetContext
        val file=java.io.File.createTempFile("example",".ipk",ctx.cacheDir)
        try {
            registry.context.assets.open("dev.tvcheck.fixture_"+version+"_all.ipk").use{input->
                file.outputStream().use{output->input.copyTo(output)}
            }
            Tv(Vault(ctx).credentials()).use{tv->
                val active=tv.apps()
                check(active.isEmpty()||active==listOf(APP))
                if(APP in active)check(!tv.snapshot().getBoolean("playing"))
                tv.install(file,file.inputStream().use{hash(it)},active)
            }
        }finally{file.delete()}
    }
}
