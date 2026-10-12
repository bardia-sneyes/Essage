package com.essage.core.mms

import com.essage.core.mms.HeaderField as H

/** Entry point: MMS PDU parsing and encoding (OMA-TS-MMS-ENC 1.2/1.3 over WSP encoding). */
object MmsPdu {
    /** Parses any supported PDU; throws [MmsParseException] on malformed/unsupported input. */
    fun parse(bytes: ByteArray): Pdu = try {
        PduParser(bytes).parse()
    } catch (e: MmsParseException) {
        throw e
    } catch (e: RuntimeException) {
        throw MmsParseException("Malformed MMS PDU: ${e.message}", e)
    }

    /**
     * Encodes [SendReq], [NotifyRespInd], [AcknowledgeInd] and [ReadRecInd].
     * @throws IllegalArgumentException for other PDU types or unencodable values.
     */
    fun encode(pdu: Pdu): ByteArray = PduEncoder.encode(pdu)
}

/** Every header the parser understands, collected before the PDU type is assembled. */
private class Headers {
    var messageType: Int? = null
    var transactionId: String? = null
    var mmsVersion: Int? = null
    var messageId: String? = null
    var date: Long? = null
    var from: String? = null
    val to = ArrayList<String>()
    val cc = ArrayList<String>()
    val bcc = ArrayList<String>()
    var subject: String? = null
    var messageClass: String? = null
    var messageSize: Long? = null
    var expiry: Long? = null
    var expiryAbsolute = false
    var deliveryReport: Int? = null
    var readReport: Int? = null
    var reportAllowed: Int? = null
    var responseStatus: Int? = null
    var responseText: String? = null
    var status: Int? = null
    var retrieveStatus: Int? = null
    var readStatus: Int? = null
    var contentLocation: String? = null
    var contentType: ContentTypeValue? = null
}

private class PduParser(private val bytes: ByteArray) {
    private val r = WspReader(bytes)
    private val h = Headers()

    fun parse(): Pdu {
        if (bytes.isEmpty()) throw MmsParseException("Empty PDU")
        readHeaders()
        val type = h.messageType ?: throw MmsParseException("Missing X-Mms-Message-Type")
        return when (type) {
            MessageType.SEND_REQ -> SendReq(
                transactionId = required(h.transactionId, "X-Mms-Transaction-Id"),
                to = h.to.toList(),
                cc = h.cc.toList(),
                bcc = h.bcc.toList(),
                subject = h.subject,
                dateSeconds = h.date,
                messageClass = h.messageClass ?: "personal",
                expirySeconds = h.expiry,
                deliveryReport = h.deliveryReport == Token.YES,
                readReport = h.readReport == Token.YES,
                parts = body(),
                mmsVersion = version(),
            )
            MessageType.SEND_CONF -> SendConf(
                transactionId = h.transactionId,
                responseStatus = required(h.responseStatus, "X-Mms-Response-Status"),
                responseText = h.responseText,
                messageId = h.messageId,
            )
            MessageType.NOTIFICATION_IND -> NotificationInd(
                transactionId = required(h.transactionId, "X-Mms-Transaction-Id"),
                mmsVersion = version(),
                from = h.from,
                subject = h.subject,
                messageClass = h.messageClass,
                messageSize = h.messageSize ?: 0L,
                expirySeconds = h.expiry,
                contentLocation = required(h.contentLocation, "X-Mms-Content-Location"),
                expiryAbsolute = h.expiryAbsolute,
            )
            MessageType.NOTIFYRESP_IND -> NotifyRespInd(
                transactionId = required(h.transactionId, "X-Mms-Transaction-Id"),
                status = required(h.status, "X-Mms-Status"),
                reportAllowed = h.reportAllowed != Token.NO,
                mmsVersion = version(),
            )
            MessageType.RETRIEVE_CONF -> RetrieveConf(
                transactionId = h.transactionId,
                mmsVersion = version(),
                messageId = h.messageId,
                dateSeconds = h.date,
                from = h.from,
                to = h.to.toList(),
                cc = h.cc.toList(),
                subject = h.subject,
                contentType = h.contentType?.mimeType ?: ContentTypes.OCTET_STREAM,
                retrieveStatus = h.retrieveStatus,
                parts = body(),
            )
            MessageType.ACKNOWLEDGE_IND -> AcknowledgeInd(
                transactionId = required(h.transactionId, "X-Mms-Transaction-Id"),
                reportAllowed = h.reportAllowed != Token.NO,
                mmsVersion = version(),
            )
            MessageType.DELIVERY_IND -> DeliveryInd(
                messageId = h.messageId,
                to = h.to.toList(),
                dateSeconds = h.date,
                status = required(h.status, "X-Mms-Status"),
            )
            MessageType.READ_REC_IND -> ReadRecInd(
                messageId = required(h.messageId, "Message-ID"),
                to = h.to.toList(),
                readStatus = required(h.readStatus, "X-Mms-Read-Status"),
                dateSeconds = h.date,
                mmsVersion = version(),
            )
            MessageType.READ_ORIG_IND -> ReadOrigInd(
                messageId = h.messageId,
                from = h.from,
                to = h.to.toList(),
                dateSeconds = h.date,
                readStatus = required(h.readStatus, "X-Mms-Read-Status"),
            )
            else -> throw MmsParseException("Unsupported X-Mms-Message-Type 0x%02x".format(type))
        }
    }

    private fun <T> required(v: T?, name: String): T = v ?: throw MmsParseException("Missing mandatory header $name")

    private fun version(): Int = h.mmsVersion ?: MmsVersion.V1_0

    /** Reads headers until Content-Type (always last when present) or the end of the PDU. */
    private fun readHeaders() {
        while (r.hasMore()) {
            val b = r.peek()
            if (b < 0x80) {
                // Application-header: Token-text Application-specific-value.
                if (b < 32) throw MmsParseException("Invalid header field 0x%02x at offset %d".format(b, r.pos))
                r.readTextBytes()
                r.skipValue()
                continue
            }
            r.readOctet()
            when (b and 0x7F) {
                H.MESSAGE_TYPE -> h.messageType = octetValue()
                H.TRANSACTION_ID -> h.transactionId = r.readTextString()
                H.MMS_VERSION -> h.mmsVersion = octetValue()?.and(0x7F)
                H.MESSAGE_ID -> h.messageId = r.readTextString()
                H.DATE -> h.date = r.readIntegerValue()
                H.FROM -> h.from = readFrom()
                H.TO -> h.to += address()
                H.CC -> h.cc += address()
                H.BCC -> h.bcc += address()
                H.SUBJECT -> h.subject = r.readEncodedString()
                H.MESSAGE_CLASS -> h.messageClass = messageClass()
                H.MESSAGE_SIZE -> h.messageSize = r.readIntegerValue()
                H.EXPIRY -> readExpiry()
                H.DELIVERY_REPORT -> h.deliveryReport = octetValue()
                H.READ_REPORT -> h.readReport = octetValue()
                H.REPORT_ALLOWED -> h.reportAllowed = octetValue()
                H.RESPONSE_STATUS -> h.responseStatus = octetValue()
                H.RESPONSE_TEXT -> h.responseText = r.readEncodedString()
                H.STATUS -> h.status = octetValue()
                H.RETRIEVE_STATUS -> h.retrieveStatus = octetValue()
                H.READ_STATUS -> h.readStatus = octetValue()
                H.CONTENT_LOCATION -> h.contentLocation = r.readTextString()
                H.CONTENT_TYPE -> {
                    h.contentType = ContentTypes.read(r)
                    return
                }
                else -> r.skipValue()
            }
        }
    }

    /** A single-octet token (0x80..0xFF); other encodings are skipped and yield null. */
    private fun octetValue(): Int? {
        if (r.peek() >= 0x80) return r.readOctet()
        r.skipValue()
        return null
    }

    private fun address(): String = MmsAddresses.normalize(r.readEncodedString())

    /** From-value = Value-length (Address-present-token Encoded-string-value | Insert-address-token). */
    private fun readFrom(): String? {
        if (r.peek() > 31) return MmsAddresses.normalize(r.readEncodedString()) // non-conformant but seen
        val v = r.sub(r.readValueLength())
        if (!v.hasMore()) return null
        return when (v.readOctet()) {
            Token.ADDRESS_PRESENT -> if (v.hasMore()) MmsAddresses.normalize(v.readEncodedString()).ifEmpty { null } else null
            else -> null // Insert-address-token or unknown
        }
    }

    private fun messageClass(): String? {
        val b = r.peek()
        if (b >= 0x80) {
            return when (r.readOctet()) {
                0x80 -> "personal"
                0x81 -> "advertisement"
                0x82 -> "informational"
                0x83 -> "auto"
                else -> null
            }
        }
        if (b <= 31) { r.skipValue(); return null }
        return r.readTextString()
    }

    /** Expiry-value = Value-length (Absolute-token Date-value | Relative-token Delta-seconds-value). */
    private fun readExpiry() {
        val b = r.peek()
        if (b >= 0x80) { r.readOctet(); return } // malformed; ignore
        if (b > 31) { r.skipValue(); return }
        val v = r.sub(r.readValueLength())
        if (!v.hasMore()) return
        when (v.peek()) {
            Token.ABSOLUTE -> { v.readOctet(); h.expiry = v.readIntegerValue(); h.expiryAbsolute = true }
            Token.RELATIVE -> { v.readOctet(); h.expiry = v.readIntegerValue(); h.expiryAbsolute = false }
            else -> {
                // Some servers send a bare Long-integer here; its short-length was consumed as the
                // value-length, so the remaining octets are the big-endian delta.
                val raw = v.readRest()
                if (raw.size <= 8) {
                    h.expiry = raw.fold(0L) { acc, x -> (acc shl 8) or (x.toLong() and 0xFF) }
                    h.expiryAbsolute = false
                }
            }
        }
    }

    private fun body(): List<MmsPart> {
        val ct = h.contentType ?: return emptyList()
        if (!ContentTypes.isMultipart(ct.mimeType)) {
            return listOf(
                MmsPart(
                    contentType = ct.mimeType,
                    data = r.readRest(),
                    charset = ct.charset,
                    name = ct.name,
                    fileName = ct.fileName,
                ),
            )
        }
        return Multipart.read(r)
    }
}

/** The application/vnd.wap.multipart.* body format (WAP-230 section 8.5). */
internal object Multipart {
    private const val P_CONTENT_LOCATION = 0x0E
    private const val P_CONTENT_DISPOSITION = 0x2E
    private const val P_CONTENT_ID = 0x40
    private const val P_CONTENT_DISPOSITION_14 = 0x45

    fun read(r: WspReader): List<MmsPart> {
        if (!r.hasMore()) return emptyList()
        val count = r.readUintvar()
        val parts = ArrayList<MmsPart>()
        var i = 0L
        while (i < count) {
            if (!r.hasMore()) throw MmsParseException("Multipart declares $count entries but only ${parts.size} present")
            val headersLen = r.readUintvarLength()
            val dataLen = r.readUintvar()
            val hr = r.sub(headersLen)
            if (dataLen > r.remaining) throw MmsParseException("Part data length $dataLen exceeds remaining ${r.remaining}")
            val data = r.readBytes(dataLen.toInt())
            parts += readPart(hr, data)
            i++
        }
        return parts
    }

    private fun readPart(hr: WspReader, data: ByteArray): MmsPart {
        val ct = ContentTypes.read(hr)
        var contentId: String? = null
        var contentLocation: String? = null
        var dispName: String? = null
        var dispFileName: String? = null
        while (hr.hasMore()) {
            val b = hr.peek()
            if (b >= 0x80) {
                hr.readOctet()
                when (b and 0x7F) {
                    P_CONTENT_LOCATION -> contentLocation = hr.readTextString()
                    P_CONTENT_ID -> contentId = cleanContentId(hr.readQuotedString())
                    P_CONTENT_DISPOSITION, P_CONTENT_DISPOSITION_14 -> {
                        val d = readDisposition(hr)
                        dispName = d.name ?: dispName
                        dispFileName = d.fileName ?: dispFileName
                    }
                    else -> hr.skipValue()
                }
            } else if (b >= 32) {
                // Textual header: Token-text then a text value.
                val name = hr.readTextString()
                if (!hr.hasMore()) break
                val isText = hr.peek() >= 32 && hr.peek() < 0x80
                when {
                    isText && name.equals("Content-Location", true) -> contentLocation = hr.readTextString()
                    isText && name.equals("Content-ID", true) -> contentId = cleanContentId(hr.readQuotedString())
                    else -> hr.skipValue()
                }
            } else {
                // Not a valid header start; ignore the rest of this part's headers.
                break
            }
        }
        return MmsPart(
            contentType = ct.mimeType,
            data = data,
            charset = ct.charset,
            name = ct.name ?: dispName,
            fileName = dispFileName ?: ct.fileName,
            contentId = contentId,
            contentLocation = contentLocation,
        )
    }

    private fun cleanContentId(raw: String): String? =
        raw.trim().removePrefix("<").removeSuffix(">").trim().ifEmpty { null }

    /** Content-disposition-value = Value-length Disposition *(Parameter). */
    private fun readDisposition(hr: WspReader): ContentTypeValue {
        val b = hr.peek()
        if (b > 31) { hr.skipValue(); return ContentTypeValue("") }
        val v = hr.sub(hr.readValueLength())
        if (!v.hasMore()) return ContentTypeValue("")
        if (v.peek() >= 0x80) v.readOctet() else v.readTextBytes()
        var d = ContentTypeValue("")
        while (v.hasMore()) d = ContentTypes.readParameter(v, d)
        return d
    }

    fun write(w: WspWriter, parts: List<MmsPart>) {
        w.uintvar(parts.size.toLong())
        for (p in parts) {
            val hw = WspWriter()
            ContentTypes.write(hw, p.contentType, charset = p.charset, name = p.name)
            p.contentLocation?.let { hw.octet(0x80 or P_CONTENT_LOCATION).textString(it) }
            p.contentId?.let { id ->
                val bare = id.trim().removePrefix("<").removeSuffix(">")
                hw.octet(0x80 or P_CONTENT_ID).quotedString("<$bare>")
            }
            p.fileName?.let { fn ->
                hw.octet(0x80 or P_CONTENT_DISPOSITION).withLength {
                    octet(0x82) // inline
                    octet(0x80 or ContentTypes.P_FILENAME_DEP)
                    textString(fn)
                }
            }
            val headers = hw.toByteArray()
            w.uintvar(headers.size.toLong())
            w.uintvar(p.data.size.toLong())
            w.bytes(headers)
            w.bytes(p.data)
        }
    }
}

private object PduEncoder {
    fun encode(pdu: Pdu): ByteArray = when (pdu) {
        is SendReq -> sendReq(pdu)
        is NotifyRespInd -> notifyResp(pdu)
        is AcknowledgeInd -> acknowledge(pdu)
        is ReadRecInd -> readRec(pdu)
        else -> throw IllegalArgumentException("Encoding ${pdu::class.simpleName} is not supported")
    }

    private fun WspWriter.header(field: Int): WspWriter = octet(0x80 or field)

    private fun WspWriter.preamble(type: Int, transactionId: String?, version: Int): WspWriter = apply {
        require(version in 0..0x7F) { "Bad MMS version $version" }
        header(H.MESSAGE_TYPE).octet(type)
        if (transactionId != null) header(H.TRANSACTION_ID).textString(transactionId)
        header(H.MMS_VERSION).shortInteger(version)
    }

    private fun WspWriter.yesNo(field: Int, value: Boolean): WspWriter =
        header(field).octet(if (value) Token.YES else Token.NO)

    private fun WspWriter.addresses(field: Int, list: List<String>) {
        for (a in list) {
            val pdu = MmsAddresses.toPdu(a)
            require(pdu.isNotEmpty()) { "Empty address" }
            header(field).encodedString(pdu)
        }
    }

    private fun WspWriter.insertAddressFrom() {
        header(H.FROM).withLength { octet(Token.INSERT_ADDRESS) }
    }

    private fun sendReq(p: SendReq): ByteArray {
        require(p.to.isNotEmpty() || p.cc.isNotEmpty() || p.bcc.isNotEmpty()) { "SendReq needs at least one recipient" }
        require(p.parts.isNotEmpty()) { "SendReq needs at least one part" }
        val w = WspWriter().preamble(MessageType.SEND_REQ, p.transactionId, p.mmsVersion)
        p.dateSeconds?.let { w.header(H.DATE).longInteger(it) }
        w.insertAddressFrom()
        w.addresses(H.TO, p.to)
        w.addresses(H.CC, p.cc)
        w.addresses(H.BCC, p.bcc)
        p.subject?.takeIf { it.isNotEmpty() }?.let { w.header(H.SUBJECT).encodedString(it) }
        w.header(H.MESSAGE_CLASS)
        when (p.messageClass.lowercase()) {
            "personal" -> w.octet(0x80)
            "advertisement" -> w.octet(0x81)
            "informational" -> w.octet(0x82)
            "auto" -> w.octet(0x83)
            else -> w.textString(p.messageClass)
        }
        p.expirySeconds?.let { exp ->
            w.header(H.EXPIRY).withLength { octet(Token.RELATIVE); longInteger(exp) }
        }
        w.yesNo(H.DELIVERY_REPORT, p.deliveryReport)
        w.yesNo(H.READ_REPORT, p.readReport)

        // SMIL (the presentation root) goes first; it is the "start" of multipart/related.
        val smilIndex = p.parts.indexOfFirst { Smil.isSmil(it) }
        val parts = if (smilIndex < 0) {
            p.parts
        } else {
            val smil = p.parts[smilIndex].let { if (it.contentId == null) it.copy(contentId = Smil.CONTENT_ID) else it }
            listOf(smil) + p.parts.filterIndexed { i, _ -> i != smilIndex }
        }
        w.header(H.CONTENT_TYPE)
        if (smilIndex >= 0) {
            val id = parts[0].contentId!!.trim().removePrefix("<").removeSuffix(">")
            ContentTypes.write(w, ContentTypes.MULTIPART_RELATED, type = ContentTypes.SMIL, start = "<$id>")
        } else {
            ContentTypes.write(w, ContentTypes.MULTIPART_MIXED)
        }
        Multipart.write(w, parts)
        return w.toByteArray()
    }

    private fun notifyResp(p: NotifyRespInd): ByteArray {
        require(p.status in 0x80..0xFF) { "Bad X-Mms-Status ${p.status}" }
        return WspWriter().preamble(MessageType.NOTIFYRESP_IND, p.transactionId, p.mmsVersion).apply {
            header(H.STATUS).octet(p.status)
            yesNo(H.REPORT_ALLOWED, p.reportAllowed)
        }.toByteArray()
    }

    private fun acknowledge(p: AcknowledgeInd): ByteArray =
        WspWriter().preamble(MessageType.ACKNOWLEDGE_IND, p.transactionId, p.mmsVersion).apply {
            yesNo(H.REPORT_ALLOWED, p.reportAllowed)
        }.toByteArray()

    private fun readRec(p: ReadRecInd): ByteArray {
        require(p.readStatus in 0x80..0xFF) { "Bad X-Mms-Read-Status ${p.readStatus}" }
        require(p.to.isNotEmpty()) { "ReadRecInd needs a To address" }
        return WspWriter().preamble(MessageType.READ_REC_IND, null, p.mmsVersion).apply {
            header(H.MESSAGE_ID).textString(p.messageId)
            addresses(H.TO, p.to)
            insertAddressFrom()
            p.dateSeconds?.let { header(H.DATE).longInteger(it) }
            header(H.READ_STATUS).octet(p.readStatus)
        }.toByteArray()
    }
}
