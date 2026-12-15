package ru.se.ifmo.presumption.service

import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.domain.entity.CasePerson
import ru.se.ifmo.presumption.domain.entity.CasePersonId
import ru.se.ifmo.presumption.domain.entity.Person
import ru.se.ifmo.presumption.dto.CasePersonView
import ru.se.ifmo.presumption.dto.CreatePersonRequest
import ru.se.ifmo.presumption.dto.LinkPersonRequest
import ru.se.ifmo.presumption.dto.PageRequest
import ru.se.ifmo.presumption.dto.PageResponse
import ru.se.ifmo.presumption.dto.PersonCaseStatusView
import ru.se.ifmo.presumption.dto.PersonView
import ru.se.ifmo.presumption.dto.UnlinkPersonRequest
import ru.se.ifmo.presumption.dto.UpdatePersonRequest
import ru.se.ifmo.presumption.dto.toResponse
import ru.se.ifmo.presumption.exception.ConflictException
import ru.se.ifmo.presumption.exception.NotFoundException
import ru.se.ifmo.presumption.exception.ValidationException
import ru.se.ifmo.presumption.repository.CasePersonRepository
import ru.se.ifmo.presumption.repository.PersonRepository
import ru.se.ifmo.presumption.service.policy.CaseAccessPolicy
import java.time.LocalDate

/**
 * Физические лица и их участие в делах (FR-05, FR-23).
 *
 * Одна карточка лица связывается с несколькими делами, и роль хранится отдельно
 * для каждой связи. Процессуальная роль нигде не превращается в признак виновности.
 */
@Service
class PersonService(
    private val persons: PersonRepository,
    private val casePersons: CasePersonRepository,
    private val cases: CaseService,
    private val caseMapper: CaseMapper,
    private val dictionary: DictionaryService,
    private val access: CaseAccessPolicy,
) {

    /** Поиск лиц по фамилии и имени; пустой запрос возвращает всех постранично. [ids] оставляет только заданных лиц. */
    @Transactional(readOnly = true)
    fun search(query: String?, paging: PageRequest, ids: List<Long>? = null): PageResponse<PersonView> {
        val pattern = query?.trim()?.takeIf { it.isNotEmpty() }?.let(::likePattern)
        return persons.search(pattern, ids, paging.toPageable()).toResponse(::toPersonView)
    }

    /** Карточка лица. */
    @Transactional(readOnly = true)
    fun get(id: Long): PersonView = toPersonView(find(id))

    /** Добавляет лицо. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun create(request: CreatePersonRequest): PersonView {
        val person = Person()
        person.lastName = request.lastName.trim()
        person.firstName = request.firstName.trim()
        person.middleName = request.middleName?.trim()?.ifBlank { null }
        person.birthDate = request.birthDate
        person.email = request.email?.trim()?.ifBlank { null }
        person.phone = request.phone?.trim()?.ifBlank { null }
        return toPersonView(persons.save(person))
    }

    /** Изменяет данные лица; его роли в делах не затрагиваются. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun update(id: Long, request: UpdatePersonRequest): PersonView {
        val person = find(id)
        person.lastName = request.lastName.trim()
        person.firstName = request.firstName.trim()
        person.middleName = request.middleName?.trim()?.ifBlank { null }
        person.birthDate = request.birthDate
        person.email = request.email?.trim()?.ifBlank { null }
        person.phone = request.phone?.trim()?.ifBlank { null }
        return toPersonView(persons.save(person))
    }

    /** Связывает лицо с делом с процессуальной ролью. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun linkToCase(caseId: Long, request: LinkPersonRequest): CasePersonView {
        val case = cases.getEntity(caseId)
        access.requireEdit(case)
        val person = find(request.personId)
        val roleId = dictionary.proceduralRoleId(request.proceduralRoleCode)

        val validFrom = request.validFrom ?: LocalDate.now()
        if (request.validTo != null && request.validTo.isBefore(validFrom)) {
            throw ValidationException("Дата окончания роли не может быть раньше даты начала")
        }
        val id = CasePersonId(caseId, request.personId, roleId)
        if (casePersons.existsById(id)) throw ConflictException("Это лицо уже участвует в деле с такой ролью")

        val link = casePersons.save(
            CasePerson().also {
                it.id = id
                it.validFrom = validFrom
                it.validTo = request.validTo
                it.note = request.note?.trim()?.ifBlank { null }
            },
        )
        return caseMapper.toCasePersonViews(listOf(link), mapOf(request.personId to person)).first()
    }

    /** Закрывает роль лица в деле: ставит дату окончания. Сама связь остаётся в истории. */
    @PreAuthorize("hasAnyRole('INVESTIGATOR','ADMIN')")
    @Transactional
    fun unlinkFromCase(caseId: Long, personId: Long, request: UnlinkPersonRequest): CasePersonView {
        access.requireEdit(cases.getEntity(caseId))
        val roleId = dictionary.proceduralRoleId(request.proceduralRoleCode)
        val link = casePersons.findById(CasePersonId(caseId, personId, roleId)).orElse(null)
            ?: throw NotFoundException("Такая роль лица в деле не найдена")
        if (link.validTo != null) throw ValidationException("Роль уже закрыта")

        val validTo = request.validTo ?: LocalDate.now()
        if (validTo.isBefore(link.validFrom)) throw ValidationException("Дата окончания роли раньше даты начала")
        link.validTo = validTo
        return caseMapper.toCasePersonViews(listOf(casePersons.save(link)), mapOf(personId to find(personId))).first()
    }

    /** Страница участников дела с процессуальными ролями — вкладка карточки дела. */
    @Transactional(readOnly = true)
    fun listCasePersons(caseId: Long, paging: PageRequest): PageResponse<CasePersonView> {
        access.requireRead(cases.getEntity(caseId))
        val page = casePersons.findPageByCaseId(caseId, paging.toPageable())
        val personsById: Map<Long, Person> =
            persons.findAllById(page.content.map { it.id.personId }).mapNotNull { p -> p.personId?.let { it to p } }.toMap()
        return PageResponse(caseMapper.toCasePersonViews(page.content, personsById), page.number, page.size, page.totalElements, page.totalPages)
    }

    /**
     * Страница дел лица и его ролей в них по представлению `v_person_case_status`; итог суда идёт отдельным полем.
     * Отдаются только дела, карточку которых сотрудник вправе читать: посторонний следователь
     * не должен узнавать о деле лица, даже не открывая карточку дела. Право доступа применяется в запросе,
     * до разбиения на страницы, поэтому страница выходит полной, а «всего» считает только доступные дела.
     */
    @Transactional(readOnly = true)
    fun personCaseStatus(personId: Long, paging: PageRequest): PageResponse<PersonCaseStatusView> {
        find(personId)
        val pageable = paging.toPageable()
        val readable = access.readableCaseIds()
        if (readable != null && readable.isEmpty()) return PageResponse(emptyList(), pageable.pageNumber, pageable.pageSize, 0, 0)
        return persons.personCaseStatus(personId, readable == null, readable ?: listOf(-1L), pageable).toResponse {
            PersonCaseStatusView(it.caseId, it.caseNumber, it.proceduralRoleCode, it.proceduralRole, it.courtOutcome, it.verdictDate)
        }
    }

    /** Лицо по идентификатору или ошибка «не найдено». */
    fun find(id: Long): Person = persons.findById(id).orElse(null) ?: throw NotFoundException("Лицо не найдено")

    private fun toPersonView(person: Person): PersonView {
        val id = person.personId ?: 0L
        return PersonView(
            id = id,
            lastName = person.lastName,
            firstName = person.firstName,
            middleName = person.middleName,
            fullName = person.fullName(),
            birthDate = person.birthDate,
            email = person.email,
            phone = person.phone,
            caseCount = casePersons.countByIdPersonId(id),
        )
    }
}
