package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.format.annotation.DateTimeFormat
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import ru.se.ifmo.presumption.dto.ArchiveRecordView
import ru.se.ifmo.presumption.dto.ArchiveRowView
import ru.se.ifmo.presumption.dto.ArchiveSearchRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.RegisterVerdictRequest
import ru.se.ifmo.presumption.dto.StatisticsView
import ru.se.ifmo.presumption.dto.VerdictView
import ru.se.ifmo.presumption.service.ArchiveService
import ru.se.ifmo.presumption.service.StatisticsService
import ru.se.ifmo.presumption.service.VerdictService
import java.time.LocalDate

/** Приговор и архивная запись дела (FR-19). */
@Tag(name = "Приговор и архив", description = "Регистрация итогового приговора: дело завершается и попадает в архив")
@RestController
@RequestMapping("/api")
class VerdictController(
    private val verdicts: VerdictService,
    private val archive: ArchiveService,
) {

    /** Итоговый приговор по делу. */
    @Operation(summary = "Приговор по делу")
    @GetMapping("/cases/{caseId}/verdict")
    fun getByCase(@PathVariable caseId: Long): VerdictView? = verdicts.getByCase(caseId)

    /**
     * Регистрирует итоговый приговор. Судьёй всегда становится текущий сотрудник;
     * дело завершается и попадает в архив одной операцией.
     */
    @Operation(
        summary = "Зарегистрировать приговор (FR-19)",
        description = "Состав запроса: multipart/form-data с частью request (JSON) и необязательной частью document (файл). " +
            "Регистрацию выполняет функция этапа 2 fn_record_verdict: приговор, завершение дела и архивная запись",
    )
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/cases/{caseId}/verdict", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun register(
        @PathVariable caseId: Long,
        @Valid @RequestPart("request") request: RegisterVerdictRequest,
        @RequestPart("document", required = false) document: MultipartFile?,
    ): VerdictView = verdicts.register(caseId, request, document)

    /** Архивная запись дела; создаётся вместе с итоговым приговором. */
    @Operation(summary = "Архивная запись дела", description = "Запись создаётся функцией этапа 2 fn_record_verdict при регистрации приговора")
    @GetMapping("/cases/{caseId}/archive")
    fun archiveRecord(@PathVariable caseId: Long): ArchiveRecordView? = archive.getByCase(caseId)
}

/** Поиск по архиву и статистика (UC-6). */
@Tag(name = "Архив и статистика", description = "Поиск архивных дел и показатели по судьям")
@RestController
@RequestMapping("/api")
class ArchiveController(
    private val archive: ArchiveService,
    private val statistics: StatisticsService,
) {

    /** Поиск по архиву. */
    @Operation(
        summary = "Поиск по архиву (FR-20)",
        description = "Все фильтры комбинируются; поиск выполняет функция этапа 2 fn_search_archive. " +
            "Результат — страница: сотрудник видит только дела, которые вправе читать",
    )
    @GetMapping("/archive")
    fun search(@ParameterObject request: ArchiveSearchRequest): PageResponse<ArchiveRowView> = archive.search(request)

    /** Статистика по судьям за период. */
    @Operation(summary = "Статистика по судьям (FR-21)", description = "Число дел, доли исходов и средний срок наказания")
    @GetMapping("/statistics")
    fun statistics(
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) from: LocalDate,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) to: LocalDate,
    ): StatisticsView = statistics.summary(from, to)
}
