package com.gundil.lifetracking.smarthome

import org.junit.Assert.assertEquals
import org.junit.Test

/** Expected values come from an independent Python hmac/hashlib computation. */
class TuyaSignTest {
    @Test fun commandSign() {
        val body = """{"commands":[{"code":"switch_1","value":true}]}"""
        assertEquals("B9F8DEC3E60AAFFD82233B464AF047BE8BC545A70CA29C3A5B991014038F0DBE",
            TuyaSign.sign("cid", "secret123", "tok", "1700000000000", "n1", "POST", "/v1.0/devices/dev1/commands", body))
    }

    @Test fun tokenSignHasNoToken() {
        assertEquals("0AD734558FA2035FCADC6C32675940328C57C4C6506E6B3A11AF9906B0182293",
            TuyaSign.sign("cid", "secret123", "", "1700000000000", "n1", "GET", "/v1.0/token?grant_type=1", ""))
    }

    @Test fun queryKeysSorted() {
        assertEquals("/v1.0/x?a=1&b=2&c=3", TuyaSign.canonicalUrl("/v1.0/x?c=3&a=1&b=2"))
        assertEquals("/v1.0/x", TuyaSign.canonicalUrl("/v1.0/x"))
    }

    @Test fun emptyBodyHash() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", TuyaSign.sha256Hex(""))
    }
}
