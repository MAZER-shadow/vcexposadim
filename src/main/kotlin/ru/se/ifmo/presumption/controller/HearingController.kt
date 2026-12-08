package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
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
import ru.se.ifmo.presumption.dto.AttendanceRequest
import ru.se.ifmo.presumption.dto.CancelHearingRequest
import ru.se.ifmo.presumption.dto.HearingFilter
import ru.se.ifmo.presumption.dto.HearingResultRequest
import ru.se.ifmo.presumption.dto.HearingView
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.PlanHearingRequest
import ru.se.ifmo.presumption.dto.RescheduleHearingRequest
import ru.se.ifmo.presumption.service.HearingService
import ru.se.ifmo.presumption.storage.LoadedFile
import java.nio.charset.StandardCharsets

/** Судебные заседания: календарь, планирование, явка и результат (UC-5). */
@Tag(name = "Заседания", description = "Календарь заседаний, планирование, перенос, отмена, явка участников и итог")
@RestController
@RequestMapping("/api")
class HearingController(private val hearings: HearingService) {

    /** Календарь заседаний. */
    @Operation(summary = "Календарь заседаний (FR-15)", description = "Фильтры по судье, залу, делу и периоду комбинируются")
    @GetMapping("/hearings")
    fun calendar(@ParameterObject filter: HearingFilter): PageResponse<HearingView> = hearings.calendar(filter)

    /** Планирует заседание. */
    @Operation(
        summary = "Спланировать заседание (FR-16, FR-17)",
        description = "Конфликт судьи или зала даёт отказ. Участники и сотрудники получают уведомления",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/hearings")
    fun plan(@Valid @RequestBody request: PlanHearingRequest): HearingView = hearings.plan(request)

    /** Карточка заседания. */
    @Operation(summary = "Карточка заседания", description = "Участники с явкой и документы")
    @GetMapping("/hearings/{id}")
    fun get(@PathVariable id: Long): HearingView = hearings.get(id)

    /** Переносит заседание. */
    @Operation(summary = "Перенести заседание (FR-16)")
    @PostMapping("/hearings/{id}/reschedule")
    fun reschedule(@PathVariable id: Long, @Valid @RequestBody request: RescheduleHearingRequest): HearingView =
        hearings.reschedule(id, request)

    /** Отменяет заседание. */
    @Operation(summary = "Отменить заседание (FR-16)")
    @PostMapping("/hearings/{id}/cancel")
    fun cancel(@PathVariable id: Long, @Valid @RequestBody request: CancelHearingRequest): HearingView =
        hearings.cancel(id, request)

    /** Фиксирует ответ участника о явке. */
    @Operation(summary = "Зафиксировать явку участника (FR-17)")
    @PutMapping("/hearings/{id}/attendance/{participantId}")
    fun attendance(
        @PathVariable id: Long,
        @PathVariable participantId: Long,
        @Valid @RequestBody request: AttendanceRequest,
    ): HearingView = hearings.recordAttendance(id, participantId, request)

    /** Фиксирует факт проведения и итог заседания. */
    @Operation(summary = "Зафиксировать результат заседания (FR-18)")
    @PostMapping("/hearings/{id}/result")
    fun result(@PathVariable id: Long, @Valid @RequestBody request: HearingResultRequest): HearingView =
        hearings.recordResult(id, request)

    /** Прикрепляет документ к заседанию. */
    @Operation(summary = "Прикрепить документ заседания (FR-18)", description = "Состав запроса: multipart/form-data с частью file")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/hearings/{id}/documents", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun attachDocument(@PathVariable id: Long, @RequestPart("file") file: MultipartFile): HearingView =
        hearings.attachDocument(id, file)

    /** Отдаёт документ заседания. */
    @Operation(summary = "Скачать документ заседания")
    @GetMapping("/hearings/documents/{documentId}")
    fun downloadDocument(@PathVariable documentId: Long): ResponseEntity<Resource> = attachment(hearings.loadDocument(documentId))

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
