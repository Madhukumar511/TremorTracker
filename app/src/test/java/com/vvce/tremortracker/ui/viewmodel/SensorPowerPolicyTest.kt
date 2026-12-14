package com.vvce.tremortracker.ui.viewmodel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SensorPowerPolicyTest {

    @Test
    fun dashboardForegroundEnablesSamplingAndWaveformPolling() {
        val decision = SensorPowerPolicy.evaluate(
            isForeground = true,
            currentRoute = "dashboard",
            phase = TestPhase.PREPARATION
        )
        assertTrue(decision.shouldSampleSensors)
        assertTrue(decision.shouldPollWaveformUi)
    }

    @Test
    fun backgroundIdleDisablesSensorsAndPollingToSaveBattery() {
        val decision = SensorPowerPolicy.evaluate(
            isForeground = false,
            currentRoute = "dashboard",
            phase = TestPhase.PREPARATION
        )
        assertFalse(decision.shouldSampleSensors)
        assertFalse(decision.shouldPollWaveformUi)
    }

    @Test
    fun historyAndDiagnosticsTabsDisableSensorsWhenNotRecording() {
        val history = SensorPowerPolicy.evaluate(
            isForeground = true,
            currentRoute = "history",
            phase = TestPhase.PREPARATION
        )
        assertFalse(history.shouldSampleSensors)
        assertFalse(history.shouldPollWaveformUi)

        val diagnostics = SensorPowerPolicy.evaluate(
            isForeground = true,
            currentRoute = "progress",
            phase = TestPhase.PREPARATION
        )
        assertFalse(diagnostics.shouldSampleSensors)
        assertFalse(diagnostics.shouldPollWaveformUi)
    }

    @Test
    fun resultSummaryDisablesLiveSensorsUntilRetried() {
        val summary = SensorPowerPolicy.evaluate(
            isForeground = true,
            currentRoute = "guided_test",
            phase = TestPhase.RESULT_SUMMARY
        )
        assertFalse(summary.shouldSampleSensors)
        assertFalse(summary.shouldPollWaveformUi)
    }

    @Test
    fun activePocketTrialContinuesSamplingInBackgroundButPausesUiPolling() {
        val pocketTrial = SensorPowerPolicy.evaluate(
            isForeground = false,
            currentRoute = "guided_test",
            phase = TestPhase.ACTIVE_RECORDING
        )
        assertTrue(pocketTrial.shouldSampleSensors)
        assertFalse(pocketTrial.shouldPollWaveformUi)
    }
}
