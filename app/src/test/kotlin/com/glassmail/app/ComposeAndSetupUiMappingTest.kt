package com.glassmail.app

import com.glassmail.domain.mail.DraftStatus
import com.glassmail.domain.mail.MailDraft
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ComposeAndSetupUiMappingTest {

    @Test
    fun composeSendButtonStateCoversEveryDraftStatus() {
        assertEquals(
            ComposeSendButtonState("Send", enabled = true),
            composeSendButtonState(DraftStatus.DRAFT, undoCountdownSeconds = 0),
        )
        assertEquals(
            ComposeSendButtonState("Undo send", enabled = true),
            composeSendButtonState(DraftStatus.QUEUED, undoCountdownSeconds = 5),
        )
        assertEquals(
            ComposeSendButtonState("Sending", enabled = false),
            composeSendButtonState(DraftStatus.QUEUED, undoCountdownSeconds = 0),
        )
        assertEquals(
            ComposeSendButtonState("Sending", enabled = false),
            composeSendButtonState(DraftStatus.SENDING, undoCountdownSeconds = 0),
        )
        assertEquals(
            ComposeSendButtonState("Sent", enabled = false),
            composeSendButtonState(DraftStatus.SENT, undoCountdownSeconds = 0),
        )
        assertEquals(
            ComposeSendButtonState("Send again", enabled = true),
            composeSendButtonState(DraftStatus.FAILED, undoCountdownSeconds = 0),
        )
        assertEquals(
            ComposeSendButtonState("Send again", enabled = true),
            composeSendButtonState(DraftStatus.UNCERTAIN, undoCountdownSeconds = 0),
        )
        assertEquals(6, DraftStatus.entries.size)
    }

    @Test
    fun composeStatusLineCoversEveryDraftStatus() {
        assertEquals("Draft saved", composeStatusLine(DraftStatus.DRAFT, 0))
        assertEquals("Sending in 7 seconds", composeStatusLine(DraftStatus.QUEUED, 7))
        assertEquals("Sending", composeStatusLine(DraftStatus.QUEUED, 0))
        assertEquals("Sending", composeStatusLine(DraftStatus.SENDING, 0))
        assertEquals("Sent", composeStatusLine(DraftStatus.SENT, 0))
        assertEquals("Not sent", composeStatusLine(DraftStatus.FAILED, 0))
        assertEquals("Not sent", composeStatusLine(DraftStatus.UNCERTAIN, 0))
    }

    @Test
    fun composeTitleReflectsNewReplyAndForward() {
        assertEquals("New message", composeTitle(MailDraft("1", "acc")))
        assertEquals("Reply", composeTitle(MailDraft("2", "acc", inReplyTo = "<msg@id>")))
        assertEquals("Forward", composeTitle(MailDraft("3", "acc", subject = "Fwd: Hello")))
    }

    @Test
    fun invalidAddressReasonReportsSpecificErrors() {
        assertNull(invalidAddressReason("user@example.com"))
        assertNotNull(invalidAddressReason("bad address@example.com"))
        assertNotNull(invalidAddressReason("missing-at.com"))
        assertNotNull(invalidAddressReason("@example.com"))
        assertNotNull(invalidAddressReason("user@localhost"))
        assertNull(invalidAddressesReason(listOf("a@b.com", "c@d.org")))
        assertNotNull(invalidAddressesReason(listOf("a@b.com", "invalid")))
    }

    @Test
    fun setupStepAndEmailValidationMapping() {
        assertEquals("Step 1 of 2", setupStepLabel(SetupStep.ADDRESS))
        assertEquals("Step 2 of 2", setupStepLabel(SetupStep.PASSWORD))

        assertNotNull(validateSetupEmail(""))
        assertNotNull(validateSetupEmail("not-an-email"))
        assertNull(validateSetupEmail("user@gmail.com"))
    }

    @Test
    fun setupPasswordSanitizationStripsWhitespace() {
        assertEquals("abcd1234efgh5678", sanitizeAppPasswordInput("abcd 1234\tefgh\n5678"))
    }

    @Test
    fun setupButtonLabelAndInlineErrorMapping() {
        assertEquals(
            "Continue",
            setupPrimaryButtonLabel(SetupStep.ADDRESS, isWorking = false, canRetrySync = false, hasPassword = false),
        )
        assertEquals(
            "Checking…",
            setupPrimaryButtonLabel(SetupStep.PASSWORD, isWorking = true, canRetrySync = false, hasPassword = true),
        )
        assertEquals(
            "Retry sync",
            setupPrimaryButtonLabel(SetupStep.PASSWORD, isWorking = false, canRetrySync = true, hasPassword = false),
        )
        assertEquals(
            "Connect",
            setupPrimaryButtonLabel(SetupStep.PASSWORD, isWorking = false, canRetrySync = true, hasPassword = true),
        )

        assertNull(setupInlineError(AccountSetupUiState(isError = false, message = "Enter a Gmail address.")))
        assertEquals(
            "Gmail rejected the account or App Password.",
            setupInlineError(AccountSetupUiState(isError = true, message = "Gmail rejected the account or App Password.")),
        )
        assertFalse(AccountSetupUiState().isError)
        assertTrue(AccountSetupUiState(isError = true, message = "err").isError)
    }
}
