package ru.se.ifmo.presumption.service

import org.springframework.stereotype.Component
import ru.se.ifmo.presumption.domain.entity.Hearing
import ru.se.ifmo.presumption.domain.entity.HearingParticipant
import ru.se.ifmo.presumption.domain.entity.Person
import ru.se.ifmo.presumption.dto.HearingDocumentView
import ru.se.ifmo.presumption.dto.HearingParticipantView
import ru.se.ifmo.presumption.dto.HearingView
import ru.se.ifmo.presumption.repository.CourtroomRepository
import ru.se.ifmo.presumption.repository.HearingDocumentRepository
import ru.se.ifmo.presumption.repository.HearingParticipantRepository
import ru.se.ifmo.presumption.repository.PersonRepository

/**
 * Строит представления заседаний: зал, судья, участники и документы.
 * Справочные поля загружаются пачкой.
 */
@Component
class HearingMapper(
    private val courtrooms: CourtroomRepository,
    private val participants: HearingParticipantRepository,
    private val documents: HearingDocumentRepository,
    private val persons: PersonRepository,
    private val dictionary: DictionaryService,
) {

    /** Заседания без участников и документов — для календаря. */
    fun toHearingViews(list: List<Hearing>, caseNumbers: Map<Long, String>): List<HearingView> {
        if (list.isEmpty()) return emptyList()
        val courtroomById = courtrooms.findAllById(list.map { it.courtroomId }).associateBy { it.courtroomId }
        val names = dictionary.employeeNames(list.flatMap { listOf(it.judgeId, it.createdBy) })
        return list.map { h ->
            val courtroom = courtroomById[h.courtroomId]
            HearingView(
                id = h.hearingId!!,
                caseId = h.caseId,
                caseNumber = caseNumbers[h.caseId] ?: "",
                judgeId = h.judgeId,
                judgeName = names[h.judgeId] ?: "",
                courtroomId = h.courtroomId,
                courtroomName = courtroom?.name ?: "",
                startsAt = h.startsAt,
                endsAt = h.endsAt,
                status = h.status.code,
                resultSummary = h.resultSummary,
                createdByName = names[h.createdBy],
                participants = emptyList(),
                documents = emptyList(),
            )
        }
    }

    /** Карточка заседания: с участниками, их явкой и документами. */
    fun toHearingView(hearing: Hearing, caseNumber: String): HearingView {
        val id = hearing.hearingId!!
        val base = toHearingViews(listOf(hearing), mapOf(hearing.caseId to caseNumber)).first()
        return base.copy(
            participants = toParticipantViews(participants.findByIdHearingId(id)),
            documents = toDocumentViews(documents.findByHearingIdOrderByUploadedAtAsc(id)),
        )
    }

    /** Участники заседания со статусом явки. */
    fun toParticipantViews(rows: List<HearingParticipant>): List<HearingParticipantView> {
        val personById: Map<Long, Person> = persons.findAllById(rows.map { it.id.personId }).mapNotNull { p -> p.personId?.let { it to p } }.toMap()
        val registrars = dictionary.employeeNames(rows.mapNotNull { it.updatedBy })
        return rows.map { p ->
            HearingParticipantView(
                personId = p.id.personId,
                fullName = personById[p.id.personId]?.fullName() ?: "",
                attendanceStatus = p.attendanceStatus.code,
                responseAt = p.responseAt,
                responseRegisteredByName = p.updatedBy?.let { registrars[it] },
            )
        }
    }

    /** Документы заседания. */
    fun toDocumentViews(rows: List<ru.se.ifmo.presumption.domain.entity.HearingDocument>): List<HearingDocumentView> {
        val uploaders = dictionary.employeeNames(rows.map { it.uploadedBy })
        return rows.map { d ->
            HearingDocumentView(
                id = d.hearingDocumentId!!,
                originalName = d.originalName,
                mimeType = d.mimeType,
                sizeBytes = d.sizeBytes,
                uploadedAt = d.uploadedAt,
                uploadedByName = uploaders[d.uploadedBy],
            )
        }
    }
}
