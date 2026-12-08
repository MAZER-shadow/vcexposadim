package ru.se.ifmo.presumption.domain.enums

import jakarta.persistence.AttributeConverter
import jakarta.persistence.Converter

/** Значение, у которого есть строковый код — так оно записано в базе. */
interface Coded {
    val code: String
}

/** Находит элемент перечисления по коду из базы; неизвестный код — ошибка. */
inline fun <reified E> enumByCode(code: String): E where E : Enum<E>, E : Coded =
    enumValues<E>().firstOrNull { it.code == code }
        ?: throw IllegalArgumentException("Неизвестный код «$code» для ${E::class.simpleName}")

/** Коды ролей справочника `roles` — те же строки использует `@PreAuthorize` через `ROLE_<код>`. */
enum class RoleCode(override val code: String) : Coded {
    INVESTIGATOR("INVESTIGATOR"),
    PROSECUTOR("PROSECUTOR"),
    PROSECUTOR_HEAD("PROSECUTOR_HEAD"),
    JUDGE("JUDGE"),
    COURT_CLERK("COURT_CLERK"),
    EVIDENCE_OFFICER("EVIDENCE_OFFICER"),
    ADMIN("ADMIN");

    companion object {
        /** Роль по коду из базы или `null`, если код неизвестен. */
        fun fromCode(code: String): RoleCode? = entries.firstOrNull { it.code == code }
    }
}

/** Стадии дела из отчёта этапа 1: регистрация, расследование, передача в суд, рассмотрение, завершение, архивирование. */
enum class CaseStatusCode(override val code: String) : Coded {
    REGISTERED("registered"),
    INVESTIGATION("investigation"),
    TRANSFERRED_TO_COURT("transferred_to_court"),
    HEARING("hearing"),
    COMPLETED("completed"),
    ARCHIVED("archived");
}

/** Процессуальная роль лица в деле. Сам по себе статус не означает виновности (FR-23). */
enum class ProceduralRoleCode(override val code: String) : Coded {
    SUSPECT("suspect"),
    ACCUSED("accused"),
    VICTIM("victim"),
    WITNESS("witness"),
    OTHER("other");
}

/** Состояния заседания из отчёта этапа 1: запланировано, подтверждено, проведено, перенесено, отменено. */
enum class HearingStatus(override val code: String) : Coded {
    SCHEDULED("scheduled"),
    CONFIRMED("confirmed"),
    COMPLETED("completed"),
    POSTPONED("postponed"),
    CANCELLED("cancelled");

    /** Терминальные состояния: из них уже нельзя перейти в другое. */
    val isTerminal: Boolean get() = this == COMPLETED || this == CANCELLED

    /** Допустимые следующие состояния; порядок — из правил шага 3 фазы 3 README. */
    fun next(): Set<HearingStatus> = when (this) {
        SCHEDULED -> setOf(CONFIRMED, POSTPONED, CANCELLED, COMPLETED)
        CONFIRMED -> setOf(POSTPONED, CANCELLED, COMPLETED)
        POSTPONED -> setOf(CONFIRMED, POSTPONED, CANCELLED, COMPLETED)
        COMPLETED, CANCELLED -> emptySet()
    }
}

/** Статус допуска доказательства к делу (FR-09). */
enum class AdmissibilityStatus(override val code: String) : Coded {
    UNDER_REVIEW("under_review"),
    ADMITTED("admitted"),
    EXCLUDED("excluded");
}

/** Явка участника заседания (FR-17). Прочтение уведомления — другое состояние. */
enum class AttendanceStatus(override val code: String) : Coded {
    PENDING("pending"),
    CONFIRMED("confirmed"),
    DECLINED("declined"),
    PRESENT("present"),
    ABSENT("absent");
}

/** Состояние контрольного срока. `overdue` ставит процедура этапа 2. */
enum class DeadlineStatus(override val code: String) : Coded {
    OPEN("open"),
    OVERDUE("overdue"),
    COMPLETED("completed"),
    CANCELLED("cancelled");
}

/** Результат приговора. Относится к делу, а не к процессуальному статусу лица. */
enum class VerdictOutcome(override val code: String) : Coded {
    CONVICTION("conviction"),
    ACQUITTAL("acquittal"),
    DISMISSAL("dismissal");
}

/** Канал уведомления. В системе уведомления создаются с каналом `in_app`; остальные — из справочника этапа 2. */
enum class NotificationChannel(override val code: String) : Coded {
    IN_APP("in_app"),
    EMAIL("email"),
    SMS("sms");
}

/** Состояние доставки уведомления: создано, отправлено, прочитано, не доставлено. */
enum class DeliveryStatus(override val code: String) : Coded {
    CREATED("created"),
    SENT("sent"),
    READ("read"),
    FAILED("failed");
}

/*
 * Конвертеры: в базе значения записаны строками-кодами, в коде — типами-перечислениями.
 * autoApply = true — Hibernate применяет конвертер ко всем свойствам этого типа.
 * Оба метода допускают null: по JPA 3.2 (Hibernate 7) конвертер вызывается и для пустых значений —
 * например, для пустого параметра запроса.
 */

/** Конвертер статуса заседания. */
@Converter(autoApply = true)
class HearingStatusConverter : AttributeConverter<HearingStatus, String> {
    /** Записывает статус заседания его кодом. */
    override fun convertToDatabaseColumn(attribute: HearingStatus?): String? = attribute?.code
    /** Читает статус заседания по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): HearingStatus? = dbData?.let { enumByCode(it) }
}

/** Конвертер статуса допуска доказательства. */
@Converter(autoApply = true)
class AdmissibilityStatusConverter : AttributeConverter<AdmissibilityStatus, String> {
    /** Записывает статус допуска его кодом. */
    override fun convertToDatabaseColumn(attribute: AdmissibilityStatus?): String? = attribute?.code
    /** Читает статус допуска по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): AdmissibilityStatus? = dbData?.let { enumByCode(it) }
}

/** Конвертер статуса явки участника заседания. */
@Converter(autoApply = true)
class AttendanceStatusConverter : AttributeConverter<AttendanceStatus, String> {
    /** Записывает статус явки его кодом. */
    override fun convertToDatabaseColumn(attribute: AttendanceStatus?): String? = attribute?.code
    /** Читает статус явки по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): AttendanceStatus? = dbData?.let { enumByCode(it) }
}

/** Конвертер состояния контрольного срока. */
@Converter(autoApply = true)
class DeadlineStatusConverter : AttributeConverter<DeadlineStatus, String> {
    /** Записывает состояние срока его кодом. */
    override fun convertToDatabaseColumn(attribute: DeadlineStatus?): String? = attribute?.code
    /** Читает состояние срока по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): DeadlineStatus? = dbData?.let { enumByCode(it) }
}

/** Конвертер результата приговора. */
@Converter(autoApply = true)
class VerdictOutcomeConverter : AttributeConverter<VerdictOutcome, String> {
    /** Записывает результат приговора его кодом. */
    override fun convertToDatabaseColumn(attribute: VerdictOutcome?): String? = attribute?.code
    /** Читает результат приговора по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): VerdictOutcome? = dbData?.let { enumByCode(it) }
}

/** Конвертер канала уведомления. */
@Converter(autoApply = true)
class NotificationChannelConverter : AttributeConverter<NotificationChannel, String> {
    /** Записывает канал уведомления его кодом. */
    override fun convertToDatabaseColumn(attribute: NotificationChannel?): String? = attribute?.code
    /** Читает канал уведомления по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): NotificationChannel? = dbData?.let { enumByCode(it) }
}

/** Конвертер состояния доставки уведомления. */
@Converter(autoApply = true)
class DeliveryStatusConverter : AttributeConverter<DeliveryStatus, String> {
    /** Записывает статус доставки его кодом. */
    override fun convertToDatabaseColumn(attribute: DeliveryStatus?): String? = attribute?.code
    /** Читает статус доставки по коду из базы. */
    override fun convertToEntityAttribute(dbData: String?): DeliveryStatus? = dbData?.let { enumByCode(it) }
}
