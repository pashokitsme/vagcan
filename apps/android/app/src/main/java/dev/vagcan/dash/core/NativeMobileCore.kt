package dev.vagcan.dash.core

import dev.vagcan.mobile.BleLinkReassembler
import dev.vagcan.mobile.ChannelSummary
import dev.vagcan.mobile.DashSeed
import dev.vagcan.mobile.DashSeedBoundAlarm
import dev.vagcan.mobile.DashSeedChannel
import dev.vagcan.mobile.DashSeedDriftAlarm
import dev.vagcan.mobile.DashSeedPage
import dev.vagcan.mobile.DashSeedStopwatch
import dev.vagcan.mobile.DecodedChannelReading
import dev.vagcan.mobile.DecodedDtc
import dev.vagcan.mobile.DecodedValueKind
import dev.vagcan.mobile.LinkOutcome
import dev.vagcan.mobile.LinkPiece
import dev.vagcan.mobile.LoadedProfile
import dev.vagcan.mobile.MobileCoreException
import dev.vagcan.mobile.ProfileSummary
import dev.vagcan.mobile.SubscriptionPriority
import dev.vagcan.mobile.UnitSummary
import dev.vagcan.mobile.encodeHello as nativeEncodeHello
import dev.vagcan.mobile.encodeReadDtcPdu as nativeEncodeReadDtcPdu
import dev.vagcan.mobile.encodeRequest as nativeEncodeRequest
import dev.vagcan.mobile.encodeSubscribe as nativeEncodeSubscribe
import dev.vagcan.mobile.encodeUnsubscribe as nativeEncodeUnsubscribe
import dev.vagcan.mobile.guardLimits as nativeGuardLimits

/**
 * Production [MobileCoreBridge] delegating 100% of link framing, reassembly, `.vagprofile`
 * verification, measurement scaling, and DTC decoding directly to Rust UniFFI bindings
 * (`dev.vagcan.mobile.*`).
 */
class NativeMobileCore : MobileCoreBridge {
    override fun guardLimits(): GuardLimitsData {
        val limits = nativeGuardLimits()
        return GuardLimitsData(
            maxRequestBytes = limits.maxRequestBytes.toInt(),
            maxSubscriptions = limits.maxSubscriptions.toInt(),
            minPeriodMs = limits.minPeriodMs.toInt(),
            maxTimingSubscriptions = limits.maxTimingSubscriptions.toInt(),
        )
    }

    override fun encodeHello(): ByteArray = nativeEncodeHello()

    override fun encodeUnsubscribe(sub: Int): ByteArray =
        nativeEncodeUnsubscribe(requireUShort(sub, "sub"))

    override fun encodeReadDtcPdu(statusMask: Int): ByteArray =
        nativeEncodeReadDtcPdu(requireUByte(statusMask, "statusMask"))

    override fun encodeSubscribe(
        sub: Int,
        requestId: Int,
        responseId: Int,
        did: Int,
        periodMs: Int,
        priority: SubscriptionPriorityData,
    ): Result<ByteArray> = runNativeCall {
        val nativePriority = when (priority) {
            SubscriptionPriorityData.NORMAL -> SubscriptionPriority.NORMAL
            SubscriptionPriorityData.TIMING -> SubscriptionPriority.TIMING
        }
        nativeEncodeSubscribe(
            sub = requireUShort(sub, "sub"),
            requestId = requireUShort(requestId, "requestId"),
            responseId = requireUShort(responseId, "responseId"),
            did = requireUShort(did, "did"),
            periodMs = requireUShort(periodMs, "periodMs"),
            priority = nativePriority,
        )
    }

    override fun encodeRequest(
        seq: Int,
        requestId: Int,
        responseId: Int,
        pdu: ByteArray,
    ): Result<ByteArray> = runNativeCall {
        nativeEncodeRequest(
            seq = requireUByte(seq, "seq"),
            requestId = requireUShort(requestId, "requestId"),
            responseId = requireUShort(responseId, "responseId"),
            pdu = pdu,
        )
    }

    override fun newReassembler(): LinkReassemblerHandle =
        NativeLinkReassembler(BleLinkReassembler())

    override fun loadProfile(
        gzipBytes: ByteArray,
        expectedSha256: String?,
    ): Result<ProfileHandle> = runNativeCall {
        NativeProfileHandle(LoadedProfile.fromBundleBytes(gzipBytes, expectedSha256))
    }

    private class NativeLinkReassembler(
        private val inner: BleLinkReassembler,
    ) : LinkReassemblerHandle {
        override fun push(chunk: ByteArray): List<LinkPieceData> =
            inner.push(chunk).map(::toPieceData)

        override fun reset() = inner.reset()

        override fun close() = inner.close()
    }

    private class NativeProfileHandle(
        private val inner: LoadedProfile,
    ) : ProfileHandle {
        override fun summary(): ProfileSummaryData = toSummaryData(inner.summary())

        override fun units(): List<UnitSummaryData> =
            inner.units().map(::toUnitSummaryData).sortedWith(UnitSummaryData.BY_NUMBER)

        override fun channelsForUnit(requestId: Int): List<ChannelSummaryData> =
            inner.channelsForUnit(requireUShort(requestId, "requestId")).map(::toChannelSummaryData)

        override fun allChannels(): List<ChannelSummaryData> =
            inner.allChannels().map(::toChannelSummaryData)

        override fun dashSeed(): DashSeedData? = inner.dashSeed()?.let(::toDashSeedData)

        override fun decodeReadingPdu(
            requestId: Int,
            did: Int,
            pdu: ByteArray,
        ): Result<List<DecodedReadingData>> = runNativeCall {
            inner.decodeReadingPdu(
                requestId = requireUShort(requestId, "requestId"),
                did = requireUShort(did, "did"),
                pdu = pdu,
            ).map(::toDecodedReadingData)
        }

        override fun decodeDtcPdu(
            requestId: Int,
            pdu: ByteArray,
        ): Result<List<DecodedDtcData>> = runNativeCall {
            inner.decodeDtcPdu(
                requestId = requireUShort(requestId, "requestId"),
                pdu = pdu,
            ).map(::toDecodedDtcData)
        }

        override fun sampleDtcs(requestId: Int, limit: Int): List<DecodedDtcData> =
            inner.sampleDtcs(
                requestId = requireUShort(requestId, "requestId"),
                limit = limit.coerceIn(0, 8).toUInt(),
            ).map(::toDecodedDtcData)

        override fun close() = inner.close()
    }

    companion object {
        private fun requireUByte(value: Int, name: String): UByte {
            require(value in 0..0xFF) { "$name out of uint8 range: $value" }
            return value.toUByte()
        }

        private fun requireUShort(value: Int, name: String): UShort {
            require(value in 0..0xFFFF) { "$name out of uint16 range: $value" }
            return value.toUShort()
        }

        private inline fun <T> runNativeCall(block: () -> T): Result<T> =
            try {
                Result.success(block())
            } catch (e: MobileCoreException) {
                Result.failure(IllegalStateException(formatMobileCoreException(e), e))
            } catch (e: IllegalArgumentException) {
                Result.failure(e)
            }

        private fun formatMobileCoreException(e: MobileCoreException): String = when (e) {
            is MobileCoreException.ForbiddenService -> {
                val hex = e.sid.toInt().toString(16).uppercase().padStart(2, '0')
                "service 0x$hex is forbidden on this read-only link"
            }

            is MobileCoreException.ProgrammingSessionForbidden ->
                "programming session (0x10 0x02) is forbidden on this link"

            is MobileCoreException.RequestTooLong ->
                "request length ${e.len} exceeds maximum ${e.max} bytes"

            is MobileCoreException.PeriodTooShort ->
                "subscription period ${e.periodMs} ms is below minimum ${e.minPeriodMs} ms"

            is MobileCoreException.LinkProtocol -> "link protocol error: ${e.detail}"
            is MobileCoreException.Profile -> "profile error: ${e.detail}"
            is MobileCoreException.Uds -> "UDS error: ${e.detail}"
        }

        private fun toOutcomeData(outcome: LinkOutcome): LinkOutcomeData = when (outcome) {
            is LinkOutcome.Pdu -> LinkOutcomeData.Pdu(outcome.bytes)
            is LinkOutcome.NoAnswer -> LinkOutcomeData.NoAnswer
            is LinkOutcome.Refused -> LinkOutcomeData.Refused(outcome.reason)
            is LinkOutcome.BusError -> LinkOutcomeData.BusError(outcome.reason)
        }

        private fun toPieceData(piece: LinkPiece): LinkPieceData = when (piece) {
            is LinkPiece.HelloReply -> LinkPieceData.HelloReply(
                image = piece.image,
                version = piece.version,
                planId = piece.planId,
            )

            is LinkPiece.Answer -> LinkPieceData.Answer(
                seq = piece.seq.toInt(),
                outcome = toOutcomeData(piece.outcome),
            )

            is LinkPiece.Reading -> LinkPieceData.Reading(
                sub = piece.sub.toInt(),
                atMs = piece.atMs.toLong(),
                outcome = toOutcomeData(piece.outcome),
            )

            is LinkPiece.Text -> LinkPieceData.Text(piece.bytes)
            is LinkPiece.FrameError -> LinkPieceData.FrameError(piece.detail)
        }

        private fun toSummaryData(summary: ProfileSummary): ProfileSummaryData = ProfileSummaryData(
            vin = summary.vin,
            exportedAt = summary.exportedAt,
            sourceKind = summary.sourceKind,
            project = summary.project,
            language = summary.language,
            faultLanguage = summary.faultLanguage,
            sha256 = summary.sha256,
            unitCount = summary.unitCount.toInt(),
            channelCount = summary.channelCount.toInt(),
            dtcCount = summary.dtcCount.toInt(),
            hasDashPlan = summary.hasDashPlan,
        )

        private fun toUnitSummaryData(unit: UnitSummary): UnitSummaryData = UnitSummaryData(
            requestId = unit.requestId.toInt(),
            responseId = unit.responseId.toInt(),
            number = unit.number?.toInt(),
            name = unit.name,
            partNumber = unit.partNumber,
            odxName = unit.odxName,
            odxVersion = unit.odxVersion,
            component = unit.component,
            channelCount = unit.channelCount.toInt(),
            dtcCount = unit.dtcCount.toInt(),
        )

        private fun toChannelSummaryData(ch: ChannelSummary): ChannelSummaryData = ChannelSummaryData(
            requestId = ch.requestId.toInt(),
            responseId = ch.responseId.toInt(),
            unitName = ch.unitName,
            did = ch.did.toInt(),
            bitOffset = ch.bitOffset.toInt(),
            bitLength = ch.bitLength.toInt(),
            name = ch.name,
            unitText = ch.unitText,
            textId = ch.textId,
            proven = ch.proven,
            scalingKind = ch.scalingKind,
        )

        private fun toDecodedReadingData(reading: DecodedChannelReading): DecodedReadingData =
            DecodedReadingData(
                did = reading.did.toInt(),
                bitOffset = reading.bitOffset.toInt(),
                bitLength = reading.bitLength.toInt(),
                name = reading.name,
                unitText = reading.unitText,
                value = when (val v = reading.value) {
                    is DecodedValueKind.Number -> DecodedValueData.Number(v.value)
                    is DecodedValueKind.State -> DecodedValueData.State(v.label)
                },
            )

        private fun toDecodedDtcData(dtc: DecodedDtc): DecodedDtcData = DecodedDtcData(
            rawCodeHex = dtc.rawCodeHex,
            displayCode = dtc.displayCode,
            text = dtc.text,
            statusByte = dtc.statusByte.toInt(),
            isConfirmed = dtc.isConfirmed,
            isActive = dtc.isActive,
            settled = dtc.settled,
        )

        private fun toDashSeedChannelData(ch: DashSeedChannel): DashSeedChannelData =
            DashSeedChannelData(
                requestId = ch.requestId.toInt(),
                responseId = ch.responseId.toInt(),
                did = ch.did.toInt(),
                bitOffset = ch.bitOffset.toInt(),
                bitLength = ch.bitLength.toInt(),
                decimals = ch.decimals.toInt(),
                unitText = ch.unitText,
                label = ch.label,
                proven = ch.proven,
                hz = ch.hz,
                setpoint = ch.setpoint?.toInt(),
            )

        private fun toDashSeedPageData(page: DashSeedPage): DashSeedPageData = when (page) {
            is DashSeedPage.Values -> DashSeedPageData.Values(
                title = page.title,
                channelIndices = page.channelIndices.map { it.toInt() },
                volts = page.volts,
            )

            is DashSeedPage.Chart -> DashSeedPageData.Chart(
                title = page.title,
                channelIndex = page.channelIndex.toInt(),
                min = page.min,
                max = page.max,
                volts = page.volts,
            )
        }

        private fun toDashSeedBoundAlarmData(alarm: DashSeedBoundAlarm): DashSeedBoundAlarmData =
            DashSeedBoundAlarmData(
                channelIndex = alarm.channelIndex.toInt(),
                pageIndex = alarm.pageIndex.toInt(),
                maxAt = alarm.maxAt,
                maxOff = alarm.maxOff,
                minAt = alarm.minAt,
                minOff = alarm.minOff,
            )

        private fun toDashSeedDriftAlarmData(alarm: DashSeedDriftAlarm): DashSeedDriftAlarmData =
            DashSeedDriftAlarmData(
                channelIndex = alarm.channelIndex.toInt(),
                specifiedChannelIndex = alarm.specifiedChannelIndex.toInt(),
                pageIndex = alarm.pageIndex.toInt(),
                percent = alarm.percent,
                offPercent = alarm.offPercent,
                holdMs = alarm.holdMs.toLong(),
                minSetpoint = alarm.minSetpoint,
            )

        private fun toDashSeedStopwatchData(sw: DashSeedStopwatch): DashSeedStopwatchData =
            DashSeedStopwatchData(
                speedChannel = sw.speedChannel.toInt(),
                requestId = sw.requestId.toInt(),
                responseId = sw.responseId.toInt(),
                did = sw.did.toInt(),
                bitOffset = sw.bitOffset.toInt(),
                bitLength = sw.bitLength.toInt(),
                signed = sw.signed,
                bigEndian = sw.bigEndian,
                label = sw.label,
                unitText = sw.unitText,
                kmHPerUnit = sw.kmHPerUnit,
                marks = sw.marks.map { it.toInt() },
            )

        private fun toDashSeedData(seed: DashSeed): DashSeedData = DashSeedData(
            channels = seed.channels.map(::toDashSeedChannelData),
            pages = seed.pages.map(::toDashSeedPageData),
            boundAlarms = seed.boundAlarms.map(::toDashSeedBoundAlarmData),
            stripVoltsChannel = seed.stripVoltsChannel?.toInt(),
            stopwatchSpeedChannel = seed.stopwatchSpeedChannel?.toInt(),
            driftAlarms = seed.driftAlarms.map(::toDashSeedDriftAlarmData),
            stopwatch = seed.stopwatch?.let(::toDashSeedStopwatchData),
        )
    }
}
