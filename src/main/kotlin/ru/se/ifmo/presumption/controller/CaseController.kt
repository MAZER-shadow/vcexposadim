package ru.se.ifmo.presumption.controller

import io.swagger.v3.oas.annotations.Operation
import io.swagger.v3.oas.annotations.Parameter
import io.swagger.v3.oas.annotations.tags.Tag
import jakarta.validation.Valid
import org.springdoc.core.annotations.ParameterObject
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import ru.se.ifmo.presumption.dto.CaseCardView
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.CasePersonView
import ru.se.ifmo.presumption.dto.CaseView
import ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest
import ru.se.ifmo.presumption.dto.CreateCaseRequest
import ru.se.ifmo.presumption.dto.CreateDeadlineRequest
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.DeadlineView
import ru.se.ifmo.presumption.dto.EvidenceView
import ru.se.ifmo.presumption.dto.HearingView
import ru.se.ifmo.presumption.dto.LinkPersonRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PersonCaseStatusView
import ru.se.ifmo.presumption.dto.PersonView
import ru.se.ifmo.presumption.dto.StatusChangeView
import ru.se.ifmo.presumption.dto.UnlinkPersonRequest
import ru.se.ifmo.presumption.dto.UpdateCaseRequest
import ru.se.ifmo.presumption.service.CaseService
import ru.se.ifmo.presumption.service.DeadlineService
import ru.se.ifmo.presumption.service.EvidenceService
import ru.se.ifmo.presumption.service.HearingService
import ru.se.ifmo.presumption.service.PersonService

/** Реестр уголовных дел: регистрация, карточка, статус, участники и сроки (UC-2). Доказательства и заседания дела — в [CaseContentsController]. */
@Tag(name = "Дела", description = "Реестр уголовных дел, участники дела и контрольные сроки")
@RestController
class CaseController(
    private val cases: CaseService,
    private val persons: PersonService,
    private val deadlines: DeadlineService,
) {

    /** Реестр дел с фильтрами. */
    @Operation(summary = "Реестр дел", description = "Следователь видит свои дела, прокурор — назначенные ему, остальные роли — все дела")
    @GetMapping("/api/cases")
    fun list(@ParameterObject filter: CaseFilter): PageResponse<CaseView> = cases.list(filter)

    /** Регистрирует дело. */
    @Operation(summary = "Зарегистрировать дело (FR-03)", description = "Номер дела уникален; новое дело получает статус registered")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/api/cases")
    fun create(@Valid @RequestBody request: CreateCaseRequest): CaseView = cases.create(request)

    /** Карточка дела. */
    @Operation(
        summary = "Карточка дела",
        description = "Дело, действующий прокурор и история статусов; участники, сроки, доказательства и заседания — числами для ярлыков вкладок, " +
            "сами записи грузятся страницами отдельными адресами",
    )
    @GetMapping("/api/cases/{id}")
    fun getCard(@PathVariable id: Long): CaseCardView = cases.getCard(id)

    /** Изменяет реквизиты дела. */
    @Operation(summary = "Изменить реквизиты дела")
    @PatchMapping("/api/cases/{id}")
    fun update(@PathVariable id: Long, @Valid @RequestBody request: UpdateCaseRequest): CaseView = cases.update(id, request)

    /** Переводит дело на следующую стадию. */
    @Operation(
        summary = "Сменить статус дела (FR-04)",
        description = "Доступны investigation, transferred_to_court и hearing; завершение и архивирование выполняет регистрация итогового приговора",
    )
    @PostMapping("/api/cases/{id}/status")
    fun changeStatus(@PathVariable id: Long, @Valid @RequestBody request: ChangeCaseStatusRequest): CaseView =
        cases.changeStatus(id, request)

    /** История статусов дела. */
    @Operation(summary = "История статусов дела")
    @GetMapping("/api/cases/{id}/history")
    fun history(@PathVariable id: Long): List<StatusChangeView> = cases.statusHistory(id)

    /** Участники дела постранично — вкладка карточки дела. */
    @Operation(summary = "Участники дела", description = "Страница участников по алфавиту")
    @GetMapping("/api/cases/{id}/persons")
    fun persons(@PathVariable id: Long, @ParameterObject paging: PageRequest): PageResponse<CasePersonView> = persons.listCasePersons(id, paging)

    /** Связывает лицо с делом с процессуальной ролью. */
    @Operation(summary = "Добавить участника дела (FR-05)", description = "Роль хранится отдельно для каждой связи лица с делом")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/api/cases/{id}/persons")
    fun linkPerson(@PathVariable id: Long, @Valid @RequestBody request: LinkPersonRequest): CasePersonView =
        persons.linkToCase(id, request)

    /** Закрывает роль лица в деле. */
    @Operation(summary = "Закрыть роль участника дела")
    @PostMapping("/api/cases/{id}/persons/{personId}/unlink")
    fun unlinkPerson(@PathVariable id: Long, @PathVariable personId: Long, @Valid @RequestBody request: UnlinkPersonRequest): CasePersonView =
        persons.unlinkFromCase(id, personId, request)

    /** Сроки дела постранично — вкладка карточки дела. */
    @Operation(summary = "Контрольные сроки дела", description = "Страница сроков по возрастанию даты")
    @GetMapping("/api/cases/{id}/deadlines")
    fun deadlines(@PathVariable id: Long, @ParameterObject paging: PageRequest): PageResponse<DeadlineView> = deadlines.listByCase(id, paging)

    /** Задаёт контрольный срок. */
    @Operation(summary = "Задать контрольный срок (FR-06)", description = "Напоминания создаёт процедура этапа 2 по расписанию")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/api/cases/{id}/deadlines")
    fun createDeadline(@PathVariable id: Long, @Valid @RequestBody request: CreateDeadlineRequest): DeadlineView =
        deadlines.create(id, request)
}

/** Физические лица и сроки по их идентификаторам. */
@Tag(name = "Лица и сроки", description = "Физические лица, их участие в делах и управление отдельными сроками")
@RestController
@RequestMapping("/api")
class PersonController(
    private val persons: PersonService,
    private val deadlines: DeadlineService,
) {

    /** Поиск лиц по фамилии и имени. */
    @Operation(summary = "Поиск лиц", description = "Страница списка; ids — вернуть только лица с этими идентификаторами")
    @GetMapping("/persons")
    fun search(
        @Parameter(description = "Часть фамилии или имени") @RequestParam(required = false) query: String?,
        @Parameter(description = "Идентификаторы лиц через запятую") @RequestParam(required = false) ids: List<Long>?,
        @ParameterObject paging: PageRequest,
    ) = persons.search(query, paging, ids)

    /** Добавляет лицо. */
    @Operation(summary = "Добавить лицо")
    @ResponseStatus(HttpStatus.CREATED)
    @PostMapping("/persons")
    fun create(@Valid @RequestBody request: CreatePersonRequest): PersonView = persons.create(request)

    /** Карточка лица. */
    @Operation(summary = "Карточка лица")
    @GetMapping("/persons/{id}")
    fun get(@PathVariable id: Long): PersonView = persons.get(id)

    /** Дела лица и его роли в них постранично. */
    @Operation(
        summary = "Дела лица и процессуальные роли (FR-23)",
        description = "Страница дел; роль лица и итог суда возвращаются раздельно, признака «виновен» нет. " +
            "Видны только дела, которые сотрудник вправе читать",
    )
    @GetMapping("/persons/{id}/cases")
    fun personCases(@PathVariable id: Long, @ParameterObject paging: PageRequest): PageResponse<PersonCaseStatusView> =
        persons.personCaseStatus(id, paging)

    /** Закрывает срок как исполненный. */
    @Operation(summary = "Закрыть срок как исполненный")
    @PostMapping("/deadlines/{id}/complete")
    fun completeDeadline(@PathVariable id: Long): DeadlineView = deadlines.complete(id)

    /** Отменяет срок. */
    @Operation(summary = "Отменить срок")
    @PostMapping("/deadlines/{id}/cancel")
    fun cancelDeadline(@PathVariable id: Long): DeadlineView = deadlines.cancel(id)
}

/** Доказательства и заседания в контексте дела — быстрый доступ из карточки. */
@Tag(name = "Дело: доказательства и заседания", description = "Доказательства и заседания конкретного дела")
@RestController
@RequestMapping("/api/cases/{caseId}")
class CaseContentsController(
    private val evidence: EvidenceService,
    private val hearings: HearingService,
) {

    /** Доказательства дела постранично — вкладка карточки дела. */
    @Operation(summary = "Доказательства дела", description = "Страница доказательств без файлов и передач; карточка доказательства — отдельный адрес")
    @GetMapping("/evidence")
    fun evidence(@PathVariable caseId: Long, @ParameterObject paging: PageRequest): PageResponse<EvidenceView> = evidence.listByCase(caseId, paging)

    /** Заседания дела постранично в хронологическом порядке — вкладка карточки дела. */
    @Operation(summary = "Заседания дела (FR-18)", description = "Страница заседаний в хронологическом порядке")
    @GetMapping("/hearings")
    fun hearings(@PathVariable caseId: Long, @ParameterObject paging: PageRequest): PageResponse<HearingView> = hearings.listByCase(caseId, paging)
}
