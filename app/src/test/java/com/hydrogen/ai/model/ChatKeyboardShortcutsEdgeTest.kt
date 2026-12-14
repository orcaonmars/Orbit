package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChatKeyboardShortcutsEdgeTest {
    private fun command(
        key: Char? = null,
        ctrl: Boolean = false,
        meta: Boolean = false,
        shift: Boolean = false,
        escape: Boolean = false,
        hasMessages: Boolean = true,
        findOpen: Boolean = false,
        canOpenDrawer: Boolean = true
    ) = ChatKeyboardShortcuts.resolve(key, ctrl, meta, shift, escape, hasMessages, findOpen, canOpenDrawer)

    @Test fun modifierWithoutAKeyDoesNothing() {
        assertNull(command(null, ctrl = true))
        assertNull(command(null, meta = true, shift = true))
    }

    @Test fun upperCaseLettersMatchLikeLowerCase() {
        assertEquals(ChatKeyboardAction.OPEN_CONVERSATIONS, command('K', ctrl = true))
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('F', ctrl = true))
        assertEquals(ChatKeyboardAction.NEW_CHAT, command('O', ctrl = true, shift = true))
    }

    @Test fun ctrlAndMetaTogetherStillCount() {
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('f', ctrl = true, meta = true))
        assertEquals(ChatKeyboardAction.NEW_CHAT, command('o', ctrl = true, meta = true, shift = true))
    }

    @Test fun newChatDoesNotDependOnMessagesOrTheDrawer() {
        assertEquals(
            ChatKeyboardAction.NEW_CHAT,
            command('o', ctrl = true, shift = true, hasMessages = false, canOpenDrawer = false)
        )
    }

    @Test fun findCanBeReopenedWhileFindIsAlreadyOpen() {
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('f', ctrl = true, findOpen = true))
    }

    @Test fun escapeWithCommandModifierFallsThroughToTheKeyShortcut() {
        assertEquals(ChatKeyboardAction.FIND_IN_CHAT, command('f', ctrl = true, escape = true, findOpen = true))
        assertEquals(ChatKeyboardAction.CLOSE_FIND, command('k', escape = true, findOpen = true))
    }

    @Test fun lookalikeCharactersAreNotShortcuts() {
        assertNull(command('ｆ', ctrl = true)) // fullwidth f
        assertNull(command('1', ctrl = true))
        assertNull(command(' ', ctrl = true))
    }

    @Test fun withoutCtrlOrMetaOnlyEscapeCanCloseFind() {
        val flags = listOf(false, true)
        for (key in listOf(null, 'f', 'o', 'k', 'F', 'K', 'O', 'a')) {
            for (shift in flags) for (escape in flags) for (hasMessages in flags) for (findOpen in flags) for (drawer in flags) {
                val action = command(key, shift = shift, escape = escape, hasMessages = hasMessages, findOpen = findOpen, canOpenDrawer = drawer)
                if (escape && findOpen) {
                    assertEquals(ChatKeyboardAction.CLOSE_FIND, action)
                } else {
                    assertNull("key=$key shift=$shift escape=$escape", action)
                }
            }
        }
    }
}
