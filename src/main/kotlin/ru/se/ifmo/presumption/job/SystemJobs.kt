package ru.se.ifmo.presumption.job

import org.slf4j.LoggerFactory
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.dao.DataAccessException
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import ru.se.ifmo.presumption.dbfn.DeadlineProcedureRepository
import ru.se.ifmo.presumption.service.EvidenceService
import java.time.LocalDate

/**
 * Фоновые задачи системы. Выполняются от имени системы: сотрудник не задан,
 * поэтому в аудите такие записи остаются без исполнителя.
 */
@Component
@ConditionalOnProperty(prefix = "app.scheduling", name = ["enabled"], havingValue = "true", matchIfMissing = true)
class SystemJobs(
    private val deadlineProcedure: DeadlineProcedureRepository,
    private val evidenceService: EvidenceService,
) {

    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Контроль процессуальных сроков (FR-06): каждые 15 минут процедура этапа 2
     * `pr_generate_deadline_notifications` отмечает просроченные сроки и создаёт
     * напоминания за 3 дня и сообщения о нарушении срока — по одному на срок.
     */
    @Scheduled(cron = "0 */15 * * * *")
    @Transactional
    fun remindAboutDeadlines() {
        try {
            deadlineProcedure.generateNotifications()
        } catch (e: DataAccessException) {
            log.error("Процедура напоминаний по срокам завершилась ошибкой", e)
        }
    }

    /** Контроль срока хранения доказательств (FR-11): раз в сутки напоминает держателям за 3 дня до срока. */
    @Scheduled(cron = "0 0 9 * * *")
    @Transactional
    fun remindAboutStorageExpiry() {
        try {
            val created = evidenceService.createStorageExpiryNotifications(LocalDate.now())
            if (created > 0) log.info("Создано напоминаний об истечении срока хранения: {}", created)
        } catch (e: DataAccessException) {
            log.error("Напоминания о сроке хранения завершились ошибкой", e)
        }
    }
}
