package com.v2ray.ang.fatbee

import com.v2ray.ang.dto.entities.RulesetItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FatbeeDirectTest {

    @Test
    fun normalizeCleansWhatMembersType() {
        assertEquals("www.example.com", DirectSites.normalize("  https://www.Example.com/a?b#c "))
        assertEquals("example.com", DirectSites.normalize("user@example.com:8443/path"))
        assertEquals("example.com", DirectSites.normalize("*.example.com."))
        assertEquals("example.com", DirectSites.normalize(".example.com"))
        assertEquals("a-b.example.co", DirectSites.normalize("A-B.example.co"))
    }

    @Test
    fun ipsAreKeptAsTheyAre() {
        assertEquals("1.2.3.4", DirectSites.normalize("1.2.3.4"))
        assertEquals("10.0.0.0/8", DirectSites.normalize("10.0.0.0/8"))
        assertEquals("1.2.3.4", DirectSites.normalize("http://1.2.3.4:8080/x"))
        assertEquals("2400:3200::1", DirectSites.normalize("2400:3200::1"))
        assertTrue(DirectSites.isIp("fe80::/10"))
        assertFalse(DirectSites.isIp("10.0.0.0/33"))
        assertFalse(DirectSites.isIp("256.1.1.1"))
    }

    @Test
    fun nonsenseIsRejected() {
        assertNull(DirectSites.normalize(""))
        assertNull(DirectSites.normalize("localhost"))          // 至少两段
        assertNull(DirectSites.normalize("999.1.1.1"))          // 最后一段没有字母，又不是合法 IP
        assertNull(DirectSites.normalize("-bad.example.com"))
        assertNull(DirectSites.normalize("bad-.example.com"))
        assertNull(DirectSites.normalize("例子.中国"))            // 中文域名不收
        assertNull(DirectSites.normalize("exa mple.com"))
        assertNull(DirectSites.normalize("a".repeat(64) + ".com"))
    }

    @Test
    fun storedListIsCleanedAndCapped() {
        assertEquals(listOf("example.com", "1.2.3.4"), DirectSites.decode("example.com\nEXAMPLE.com\n\nnonsense\n1.2.3.4"))
        assertEquals(DirectSites.LIMIT, DirectSites.decode((1..150).joinToString("\n") { "s$it.example.com" }).size)
        assertTrue(DirectSites.decode(null).isEmpty())
    }

    @Test
    fun rulesGoRightAfterTheQuicBlock() {
        val quic = RulesetItem(remarks = "阻断udp443", outboundTag = "block", port = "443", network = "udp")
        val google = RulesetItem(remarks = "代理Google", outboundTag = "proxy", domain = listOf("geosite:google"))
        val last = RulesetItem(remarks = "最终代理", outboundTag = "proxy", port = "0-65535")
        val direct = DirectSites.rulesets(listOf("example.com", "10.0.0.0/8", "b.example.org"))
        assertEquals(listOf("domain:example.com", "domain:b.example.org"), direct[0].domain)
        assertEquals(listOf("10.0.0.0/8"), direct[1].ip)
        assertTrue(direct.all { it.outboundTag == "direct" })

        val placed = DirectSites.place(listOf(quic, google, last), direct)
        assertEquals(listOf(quic, direct[0], direct[1], google, last), placed)
        // 再放一次（名单变了）：旧的两条被换掉，不会越堆越多
        val again = DirectSites.place(placed, DirectSites.rulesets(listOf("only.example.com")))
        assertEquals(4, again.size)
        assertEquals(listOf("domain:only.example.com"), again[1].domain)
        // 名单清空：两条都拿掉
        assertEquals(listOf(quic, google, last), DirectSites.place(again, emptyList()))
        // 没有“屏蔽 QUIC”那条时放最前面
        assertEquals(direct[0], DirectSites.place(listOf(google, last), direct)[0])
    }

    @Test
    fun onlyDomainsOrOnlyIps() {
        assertEquals(1, DirectSites.rulesets(listOf("example.com")).size)
        assertEquals(1, DirectSites.rulesets(listOf("1.2.3.4")).size)
        assertTrue(DirectSites.rulesets(emptyList()).isEmpty())
    }
}
