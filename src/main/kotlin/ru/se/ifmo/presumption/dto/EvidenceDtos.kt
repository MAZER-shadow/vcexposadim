package ru.se.ifmo.presumption.dto

import io.swagger.v3.oas.annotations.media.Schema
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.Instant
import java.time.LocalDate

/** Запрос регистрации доказательства (FR-07). */
data class CreateEvidenceRequest(
    val caseId: Long,
    @field:NotBlank @field:Schema(description = "Код типа доказательства: document, photo, digital, physical, biological", example = "digital") val evidenceTypeCode: String,
    @field:NotBlank @field:Size(max = 4000) @field:Schema(description = "Описание доказательства") val description: String,
    @field:Schema(description = "Когда получено; по умолчанию сейчас") val receivedAt: Instant? = null,
    @field:Schema(description = "Место хранения") @field:NotBlank @field:Size(max = 200) val location: String,
    @field:Schema(description = "Срок хранения; за 3 дня до него придёт напоминание (FR-11)", example = "2027-09-01") val storageExpiresAt: LocalDate? = null,
)

/** Запрос передачи доказательства (FR-08). */
data class TransferEvidenceRequest(
    @field:Schema(description = "Кому передаётся") val toEmployeeId: Long,
    @field:NotBlank @field:Size(max = 200) @field:Schema(description = "Новое место хранения") val toLocation: String,
    @field:Size(max = 1000) @field:Schema(description = "Заметка о передаче") val note: String? = null,
)

/** Запрос смены статуса допуска (FR-09). */
data class ChangeAdmissibilityRequest(
    @field:NotBlank @field:Schema(description = "Новый статус: admitted или excluded", example = "admitted") val status: String,
    @field:NotBlank @field:Size(max = 1000) @field:Schema(description = "Основание изменения — обязательно") val reason: String,
)

/** Запрос регистрации утери доказательства (FR-11). */
data class RegisterLossRequest(
    @field:NotBlank @field:Size(max = 1000) @field:Schema(description = "Что произошло с доказательством") val note: String,
)

/** Файл, прикреплённый к доказательству (FR-10). */
data class EvidenceFileView(
    val id: Long,
    val originalName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val checksumSha256: String?,
    val uploadedAt: Instant,
    val uploadedByName: String?,
)

/** Звено цепочки владения. */
data class TransferView(
    val id: Long,
    val fromEmployeeId: Long,
    val fromEmployeeName: String,
    val toEmployeeId: Long,
    val toEmployeeName: String,
    val fromLocation: String,
    val toLocation: String,
    val transferredAt: Instant,
    val note: String?,
)

/** Доказательство: карточка, файлы и цепочка владения. */
data class EvidenceView(
    val id: Long,
    val caseId: Long,
    val caseNumber: String,
    @field:Schema(description = "Код типа доказательства") val evidenceTypeCode: String,
    val evidenceTypeName: String,
    val description: String,
    val receivedAt: Instant,
    val registeredByName: String,
    @field:Schema(description = "Текущий держатель — только он может передать доказательство") val currentCustodianId: Long,
    val currentCustodianName: String,
    val currentLocation: String,
    @field:Schema(description = "Статус допуска: under_review, admitted, excluded") val admissibilityStatus: String,
    @field:Schema(description = "Основание текущего статуса допуска") val admissibilityReason: String?,
    val storageExpiresAt: LocalDate?,
    @field:Schema(description = "Доказательство утеряно") val lost: Boolean,
    val lossNote: String?,
    @field:Schema(description = "Число прикреплённых файлов") val fileCount: Long,
    @field:Schema(description = "Файлы и цепочка владения заполнены только в карточке доказательства; в списках пусты") val files: List<EvidenceFileView>,
    val transfers: List<TransferView>,
)
