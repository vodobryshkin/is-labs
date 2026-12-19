package com.github.vodobryshkin.islab1.backend.service.imports;

import com.github.vodobryshkin.islab1.backend.repository.ImportOperationRepository;
import jakarta.annotation.Resource;
import jakarta.ejb.Schedule;
import jakarta.ejb.Singleton;
import jakarta.ejb.TransactionAttribute;
import jakarta.ejb.TransactionAttributeType;
import jakarta.inject.Inject;
import jakarta.jms.JMSContext;
import jakarta.jms.Queue;

/**
 * Отправляет сохранённые в БД команды. Если сервер остановится после отправки,
 * повторная доставка продолжит ту же операцию.
 */
@Singleton
public class ImportCommandSender {
    @Inject
    private ImportOperationRepository operations;
    @Inject
    private JMSContext messages;
    @Resource(lookup = "java:/jms/queue/ImportCommands")
    private Queue commands;

    /**
     * Публикует команды в устойчивую очередь и отмечает подтверждённые отправки.
     */
    @Schedule(hour = "*", minute = "*", second = "*", persistent = false)
    @TransactionAttribute(TransactionAttributeType.NOT_SUPPORTED)
    public void dispatch() {
        for (long id : operations.pendingCommands()) {
            messages.createProducer().setProperty("operationId", id).send(commands, "");
            operations.sent(id);
        }
    }
}
