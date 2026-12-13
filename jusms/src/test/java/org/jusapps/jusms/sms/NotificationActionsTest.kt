package org.jusapps.jusms.sms

import org.jusapps.jusms.classify.Snippet
import org.jusapps.jusms.sms.NotificationActions.Action.COPY
import org.jusapps.jusms.sms.NotificationActions.Action.DELETE
import org.jusapps.jusms.sms.NotificationActions.Action.MARK_READ
import org.jusapps.jusms.sms.NotificationActions.Action.REPLY
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationActionsTest {
    private val code = Snippet("Code", "482913", Snippet.Kind.CODE)
    private val link = Snippet("Link", "https://example.com/x", Snippet.Kind.LINK)
    private val custom = listOf(MARK_READ, DELETE)

    private fun smart(category: String?, person: Boolean, copy: Snippet?, canWrite: Boolean = true) =
        NotificationActions.choose(true, custom, category, person, copy, canReply = person, canWrite = canWrite)

    @Test fun otpFromBank() = assertEquals(listOf(COPY, MARK_READ, DELETE), smart("OTP", false, code))
    @Test fun personWithLink() = assertEquals(listOf(REPLY, COPY, MARK_READ), smart("Personal", true, link))
    @Test fun personPlain() = assertEquals(listOf(REPLY, MARK_READ, DELETE), smart("Personal", true, null))
    @Test fun spam() = assertEquals(listOf(DELETE, MARK_READ), smart("Spam", false, null))
    @Test fun notDefaultApp() = assertEquals(listOf(COPY, MARK_READ), smart("OTP", false, code, canWrite = false))

    @Test fun customKeepsOrderAndSkipsWhatDoesNotApply() {
        val mine = listOf(DELETE, COPY, REPLY)
        assertEquals(listOf(DELETE, COPY), NotificationActions.choose(false, mine, "OTP", false, code, canReply = false, canWrite = true))
        assertEquals(listOf(DELETE, REPLY), NotificationActions.choose(false, mine, "Personal", true, null, canReply = true, canWrite = true))
    }

    @Test fun labels() {
        assertEquals("Copy 482913", NotificationActions.copyLabel(code))
        assertEquals("Copy link", NotificationActions.copyLabel(link))
        assertEquals("Copy PNR", NotificationActions.copyLabel(Snippet("PNR", "4521367890", Snippet.Kind.REFERENCE)))
    }
}
