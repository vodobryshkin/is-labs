package com.github.vodobryshkin.islab1.backend.cache;

import jakarta.enterprise.util.Nonbinding;
import jakarta.interceptor.InterceptorBinding;
import java.lang.annotation.ElementType;
import java.lang.annotation.Inherited;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Включает вывод статистики указанного кэша после успешного вызова метода.
 */
@Inherited
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
public @interface LogCacheStatistics {
    /**
     * Возвращает имя кэша из ehcache.xml.
     *
     * @return имя кэша для вывода статистики
     */
    @Nonbinding
    String value();
}
