package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.domain.entity.Evidence
import ru.se.ifmo.presumption.domain.entity.EvidenceTransfer
import ru.se.ifmo.presumption.dto.EvidenceFileView
import ru.se.ifmo.presumption.dto.EvidenceView
import ru.se.ifmo.presumption.dto.TransferView
import ru.se.ifmo.presumption.repository.EvidenceFileRepository
import ru.se.ifmo.presumption.repository.EvidenceTransferRepository
import ru.se.ifmo.presumption.repository.EvidenceTypeRepository

/**
 * Строит представления доказательств: карточка с файлами и цепочкой владения.
 * Справочные поля (тип, имена сотрудников) загружаются пачкой.
 */
@Component
class EvidenceMapper(
    private val evidenceTypes: EvidenceTypeRepository,
    private val files: EvidenceFileRepository,
    private val transfers: EvidenceTransferRepository,
    private val dictionary: DictionaryService,
) {

    /** Доказательства без файлов и передач — для списков; число файлов считается одним запросом на весь список. */
    fun toEvidenceViews(list: List<Evidence>, caseNumbers: Map<Long, String>): List<EvidenceView> {
        if (list.isEmpty()) return emptyList()
        val typeById = evidenceTypes.findAllById(list.map { it.evidenceTypeId }).associateBy { it.evidenceTypeId }
        val names = dictionary.employeeNames(list.flatMap { listOf(it.registeredBy, it.currentCustodianId) })
        val fileCounts = files.countByEvidenceIdIn(list.mapNotNull { it.evidenceId }).associate { it.evidenceId to it.files }
        return list.map { e ->
            val type = typeById[e.evidenceTypeId]
            EvidenceView(
                id = e.evidenceId!!,
                caseId = e.caseId,
                caseNumber = caseNumbers[e.caseId] ?: "",
                evidenceTypeCode = type?.code ?: "",
                evidenceTypeName = type?.name ?: "",
                description = e.description,
                receivedAt = e.receivedAt,
                registeredByName = names[e.registeredBy] ?: "",
                currentCustodianId = e.currentCustodianId,
                currentCustodianName = names[e.currentCustodianId] ?: "",
                currentLocation = e.currentLocation,
                admissibilityStatus = e.admissibilityStatus.code,
                admissibilityReason = e.admissibilityReason,
                storageExpiresAt = e.storageExpiresAt,
                lost = e.lostAt != null,
                lossNote = e.lossNote,
                fileCount = fileCounts[e.evidenceId] ?: 0,
                files = emptyList(),
                transfers = emptyList(),
            )
        }
    }

    /** Полная карточка доказательства: с файлами и всей цепочкой владения. */
    fun toEvidenceView(evidence: Evidence, caseNumber: String): EvidenceView {
        val id = evidence.evidenceId!!
        val base = toEvidenceViews(listOf(evidence), mapOf(evidence.caseId to caseNumber)).first()
        val fileRows = files.findByEvidenceIdOrderByUploadedAtDesc(id)
        val uploaders = dictionary.employeeNames(fileRows.map { it.uploadedBy })
        return base.copy(
            fileCount = fileRows.size.toLong(),
            files = fileRows.map { f ->
                EvidenceFileView(
                    id = f.evidenceFileId!!,
                    originalName = f.originalName,
                    mimeType = f.mimeType,
                    sizeBytes = f.sizeBytes,
                    checksumSha256 = f.checksumSha256?.trim(),
                    uploadedAt = f.uploadedAt,
                    uploadedByName = uploaders[f.uploadedBy],
                )
            },
            transfers = toTransferViews(transfers.findByEvidenceIdOrderByTransferredAtAsc(id)),
        )
    }

    /** Цепочка владения доказательством. */
    fun toTransferViews(rows: List<EvidenceTransfer>): List<TransferView> {
        val names = dictionary.employeeNames(rows.flatMap { listOf(it.fromEmployeeId, it.toEmployeeId) })
        return rows.map { t ->
            TransferView(
                id = t.transferId!!,
                fromEmployeeId = t.fromEmployeeId,
                fromEmployeeName = names[t.fromEmployeeId] ?: "",
                toEmployeeId = t.toEmployeeId,
                toEmployeeName = names[t.toEmployeeId] ?: "",
                fromLocation = t.fromLocation,
                toLocation = t.toLocation,
                transferredAt = t.transferredAt,
                note = t.note,
            )
        }
    }
}
