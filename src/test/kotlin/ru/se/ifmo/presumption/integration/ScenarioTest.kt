package ru.se.ifmo.presumption.integration

import org.junit.jupiter.api.BeforeEach
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.core.context.SecurityContextHolder
import ru.se.ifmo.presumption.dto.CaseFilter
import ru.se.ifmo.presumption.dto.CreateCaseRequest
import ru.se.ifmo.presumption.dto.CaseView
import ru.se.ifmo.presumption.service.CaseService
import ru.se.ifmo.presumption.support.IntegrationTest
import ru.se.ifmo.presumption.support.TestFixtures
import ru.se.ifmo.presumption.support.WithEmployeeFactory
import java.time.LocalDate

/**
 * Общая база интеграционных сценариев: приложение на тестовой базе и подготовленные сотрудники.
 * Данные между классами не очищаются, поэтому каждый тест берёт уникальный номер дела.
 */
@IntegrationTest
abstract class ScenarioTest {

    @Autowired
    lateinit var fixtures: TestFixtures

    @Autowired
    lateinit var jdbc: JdbcTemplate

    @Autowired
    lateinit var cases: CaseService

    @Autowired
    lateinit var security: WithEmployeeFactory

    @BeforeEach
    fun prepareUsers() = fixtures.ensureUsers()

    /** Запрос на регистрацию дела с уникальным номером и заданной категорией. */
    fun newCaseRequest(categoryCode: String = "THEFT", number: String = fixtures.caseNumber(), investigatorId: Long? = null) =
        CreateCaseRequest(
            caseNumber = number,
            registrationDate = LocalDate.now(),
            articleCode = "158.1",
            categoryCode = categoryCode,
            investigatorId = investigatorId,
            shortDescription = "Тестовое дело",
        )

    /** Дело по номеру из реестра. */
    fun caseByNumber(number: String): CaseView =
        cases.list(CaseFilter(query = number, size = 100)).content.firstOrNull { it.caseNumber == number }
            ?: error("Дело $number не найдено в реестре")

    /** Выполняет блок от имени сотрудника, не оформляя тест аннотацией [ru.se.ifmo.presumption.support.WithEmployee]. */
    fun <T> asEmployee(login: String, block: () -> T): T {
        val previous = SecurityContextHolder.getContext()
        SecurityContextHolder.setContext(security.contextFor(login))
        try {
            return block()
        } finally {
            SecurityContextHolder.setContext(previous)
        }
    }

    /** Регистрирует дело от имени тестового следователя и доводит его до стадии «передано в суд». */
    fun caseTransferredToCourt(): CaseView = asEmployee(TestFixtures.INVESTIGATOR) {
        val created = cases.create(newCaseRequest())
        cases.changeStatus(created.id, ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest("investigation"))
        cases.changeStatus(created.id, ru.se.ifmo.presumption.dto.ChangeCaseStatusRequest("transferred_to_court"))
        cases.getCard(created.id).case
    }
}
