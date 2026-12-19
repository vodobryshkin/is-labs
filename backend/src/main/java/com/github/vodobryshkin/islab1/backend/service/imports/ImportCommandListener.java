package com.github.vodobryshkin.islab1.backend.service.imports;

import jakarta.ejb.ActivationConfigProperty;
import jakarta.ejb.MessageDriven;
import jakarta.inject.Inject;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageListener;

/**
 * Получает устойчивую команду из JMS. При сбое транзакция доставки откатывается,
 * брокер повторно передаёт номер операции обработчику.
 */
@MessageDriven(activationConfig = {
    @ActivationConfigProperty(propertyName = "destinationLookup",
            propertyValue = "java:/jms/queue/ImportCommands"),
    @ActivationConfigProperty(propertyName = "destinationType", propertyValue = "jakarta.jms.Queue")
})
public class ImportCommandListener implements MessageListener {
    @Inject
    private ImportSagaOrchestrator orchestrator;

    /**
     * Запускает обработку сохранённой операции.
     *
     * @param message команда с идентификатором операции
     */
    @Override
    public void onMessage(Message message) {
        try {
            orchestrator.process(message.getLongProperty("operationId"));
        } catch (JMSException exception) {
            throw new IllegalStateException("Cannot read import command.", exception);
        }
    }
}
