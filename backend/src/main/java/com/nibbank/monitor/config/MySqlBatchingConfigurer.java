package com.nibbank.monitor.config;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * Makes MySQL JDBC batches real multi-row INSERTs ({@code rewriteBatchedStatements}) whatever JDBC URL
 * the deployment supplies, so Hibernate's {@code jdbc.batch_size} pays off without relying on every
 * environment file to carry the URL flag.
 */
@Component
public class MySqlBatchingConfigurer implements BeanPostProcessor {

    @Override
    public Object postProcessBeforeInitialization(Object bean, String beanName) {
        if (bean instanceof HikariDataSource ds && ds.getJdbcUrl() != null && ds.getJdbcUrl().startsWith("jdbc:mysql:")) {
            ds.addDataSourceProperty("rewriteBatchedStatements", "true");
        }
        return bean;
    }
}
