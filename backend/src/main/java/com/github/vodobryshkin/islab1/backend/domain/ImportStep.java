package com.github.vodobryshkin.islab1.backend.domain;

/**
 * Следующее действие фонового обработчика незавершённого импорта.
 */
public enum ImportStep {
    STORE_FILE, IMPORT_WORKERS, DELETE_FILE
}
