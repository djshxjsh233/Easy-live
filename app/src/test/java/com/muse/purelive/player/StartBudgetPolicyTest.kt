package com.muse.purelive.player

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StartBudgetPolicyTest {
    @Test fun automaticRestartsKeepEveryBudget() {
        for (r in listOf("refresh", "codecAuto", "codecRestore")) {
            assertTrue(StartBudgetPolicy.isAutomatic(r), r)
            assertFalse(StartBudgetPolicy.resetRecoveries(r), r)
            assertFalse(StartBudgetPolicy.resetCodecRestores(r), r)
        }
    }

    @Test fun manualStartsResetEveryBudget() {
        for (r in listOf("room", "summary", "quality", "lineSwitch",
            "refreshUrl", "manualRefresh", "pastedUrl", "mpvResumeReload", "autoPlayUrl")) {
            assertFalse(StartBudgetPolicy.isAutomatic(r), r)
            assertTrue(StartBudgetPolicy.resetRecoveries(r), r)
            assertTrue(StartBudgetPolicy.resetCodecRestores(r), r)
        }
    }
}
