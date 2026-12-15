package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import org.springdoc.core.annotations.ParameterObject
import jakarta.validation.Valid
import org.springframework.core.io.Resource
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import ru.se.ifmo.presumption.dto.AssignProsecutorRequest
import ru.se.ifmo.presumption.dto.AuditEntryView
import ru.se.ifmo.presumption.dto.ChangeAdmissibilityRequest
import ru.se.ifmo.presumption.dto.CreateEvidenceRequest
import ru.se.ifmo.presumption.dto.EvidenceView
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.ProsecutorProfileView
import ru.se.ifmo.presumption.dto.RegisterLossRequest
import ru.se.ifmo.presumption.dto.TransferEvidenceRequest
import ru.se.ifmo.presumption.dto.UpdateProsecutorProfileRequest
import ru.se.ifmo.presumption.service.AuditService
import ru.se.ifmo.presumption.service.EvidenceService
import ru.se.ifmo.presumption.service.ProsecutorService
import ru.se.ifmo.presumption.storage.LoadedFile
import java.nio.charset.StandardCharsets

/** Доказательства: регистрация, файлы, цепочка владения, допуск и утеря (UC-3). */
@Tag(name = "Доказательства", description = "Регистрация доказательств, файлы, передача, статус допуска и утеря")
@RestController
@RequestMapping("/api")
class EvidenceController(
    private val evidence: EvidenceService,
    private val audit: AuditService,
) {

    /** Регистрирует доказательство. */
    @Operation(summary = "Зарегистрировать доказательство (FR-07)", description = "Регистратор становится первым держателем")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/evidences")
    fun create(@Valid @RequestBody request: CreateEvidenceRequest): EvidenceView = evidence.create(request)

    /** Карточка доказательства. */
    @Operation(summary = "Карточка доказательства", description = "Файлы и вся цепочка владения")
    @GetMapping("/evidences/{id}")
    fun get(@PathVariable id: Long): EvidenceView = evidence.get(id)

    /** Прикрепляет файл к доказательству. */
    @Operation(summary = "Прикрепить файл (FR-10)", description = "Состав запроса: multipart/form-data с частью file")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/evidences/{id}/files", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun attachFile(@PathVariable id: Long, @RequestPart("file") file: MultipartFile): EvidenceView =
        evidence.attachFile(id, file)

    /** Отдаёт файл доказательства. */
    @Operation(summary = "Скачать файл доказательства")
    @GetMapping("/evidences/files/{fileId}")
    fun downloadFile(@PathVariable fileId: Long): ResponseEntity<Resource> = attachment(evidence.loadFile(fileId))

    /** Передаёт доказательство новому держателю. */
    @Operation(summary = "Передать доказательство (FR-08)", description = "Выполняет функция этапа 2 fn_transfer_evidence; доступно только текущему держателю")
    @PostMapping("/evidences/{id}/transfers")
    fun transfer(@PathVariable id: Long, @Valid @RequestBody request: TransferEvidenceRequest): EvidenceView =
        evidence.transfer(id, request)

    /** Меняет статус допуска с основанием. */
    @Operation(summary = "Сменить статус допуска (FR-09)", description = "Основание обязательно; прежние значения остаются в аудите")
    @PostMapping("/evidences/{id}/admissibility")
    fun changeAdmissibility(@PathVariable id: Long, @Valid @RequestBody request: ChangeAdmissibilityRequest): EvidenceView =
        evidence.changeAdmissibility(id, request)

    /** Регистрирует утерю. */
    @Operation(summary = "Зарегистрировать утерю (FR-11)", description = "Держатель получит уведомление; утерянное доказательство нельзя передать")
    @PostMapping("/evidences/{id}/loss")
    fun registerLoss(@PathVariable id: Long, @Valid @RequestBody request: RegisterLossRequest): EvidenceView =
        evidence.registerLoss(id, request)

    /** История изменений доказательства из журнала аудита. */
    @Operation(summary = "История изменений доказательства", description = "Записи журнала аудита по объекту, включая смены допуска")
    @GetMapping("/evidences/{id}/history")
    fun history(@PathVariable id: Long, @ParameterObject paging: PageRequest): PageResponse<AuditEntryView> =
        audit.objectHistory("evidences", id, paging)

    /** Отдаёт файл как вложение с оригинальным именем. */
    private fun attachment(file: LoadedFile): ResponseEntity<Resource> {
        val disposition = ContentDisposition.attachment().filename(file.originalName, StandardCharsets.UTF_8).build()
        return ResponseEntity.ok()
            .contentType(MediaType.parseMediaType(file.mimeType))
            .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
            .contentLength(file.sizeBytes)
            .body(file.resource)
    }
}

/** Прокуроры: профили, рекомендации и назначения (UC-4). */
@Tag(name = "Прокуроры", description = "Профили прокуроров, рекомендация кандидатов и назначение на дело")
@RestController
@RequestMapping("/api")
class ProsecutorController(private val prosecutors: ProsecutorService) {

    /** Профили прокуроров постранично с поиском по ФИО. */
    @Operation(summary = "Профили прокуроров", description = "Страница списка; поиск по ФИО применяется до разбиения на страницы")
    @GetMapping("/prosecutors")
    fun list(
        @Parameter(description = "Поиск по ФИО") query: String?,
        @ParameterObject paging: PageRequest,
    ): PageResponse<ProsecutorProfileView> = prosecutors.listProfiles(query, paging)

    /** Профиль одного прокурора. */
    @Operation(summary = "Профиль прокурора")
    @GetMapping("/prosecutors/{employeeId}")
    fun getProfile(@PathVariable employeeId: Long) = prosecutors.getProfile(employeeId)

    /** Ведёт профиль прокурора. */
    @Operation(summary = "Изменить профиль прокурора (FR-12)")
    @PutMapping("/prosecutors/{employeeId}/profile")
    fun updateProfile(@PathVariable employeeId: Long, @Valid @RequestBody request: UpdateProsecutorProfileRequest) =
        prosecutors.updateProfile(employeeId, request)

    /** Подбирает кандидатов на дело. */
    @Operation(summary = "Кандидаты на назначение (FR-13)", description = "Выполняет функция этапа 2 fn_recommend_prosecutor")
    @GetMapping("/cases/{caseId}/prosecutor-candidates")
    fun recommend(@PathVariable caseId: Long) = prosecutors.recommend(caseId)

    /** Назначает прокурора на дело. */
    @Operation(summary = "Назначить прокурора (FR-14)", description = "Выполняет функция этапа 2 fn_assign_prosecutor")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/cases/{caseId}/prosecutor")
    fun assign(@PathVariable caseId: Long, @Valid @RequestBody request: AssignProsecutorRequest) =
        prosecutors.assign(caseId, request)

    /** История назначений по делу. */
    @Operation(summary = "История назначений по делу")
    @GetMapping("/cases/{caseId}/prosecutor/history")
    fun history(@PathVariable caseId: Long) = prosecutors.assignmentHistory(caseId)
}
