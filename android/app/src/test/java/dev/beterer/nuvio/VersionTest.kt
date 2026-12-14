package dev.beterer.nuvio

import org.junit.Assert.*
import org.junit.Test

class VersionTest {
    @Test fun comparison() {
        assertTrue(newer("1.10.0","1.9.9"))
        assertTrue(newer("2.0.0","1.99.99"))
        assertFalse(newer("1.5.9","1.5.9"))
        assertFalse(newer("1.5.8","1.5.9"))
    }
    @Test fun tags() {
        for(value in listOf("1.2.3-beta","v1.2.3","1.2.3/","1.2", "999999999999.0.1"))
            assertFalse(validTag(value))
        assertTrue(validTag("1.5.9"))
    }
    @Test fun digests() {
        assertFalse(validDigest(""))
        assertFalse(validDigest("sha256:"+"0".repeat(63)))
        assertTrue(validDigest("sha256:"+"a".repeat(64)))
    }
    @Test fun retryPolicy() {
        assertTrue(retryNeeded("1.6.0","1.5.9",true,true,false))
        assertFalse(retryNeeded("1.5.9","1.5.9",true,true,false))
        assertFalse(retryNeeded("1.6.0","",true,true,false))
        assertFalse(retryNeeded("1.6.0","1.5.9",true,true,true))
        assertFalse(retryNeeded("1.6.0","1.5.9",false,true,false))
        assertFalse(retryNeeded("1.6.0","1.5.9",true,false,false))
    }
}
