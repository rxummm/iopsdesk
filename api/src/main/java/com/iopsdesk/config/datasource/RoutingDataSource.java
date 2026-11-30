package com.iopsdesk.config.datasource;

import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

public class RoutingDataSource extends AbstractRoutingDataSource {

    private String defaultKey;

    public void setDefaultKey(String defaultKey) {
        this.defaultKey = defaultKey;
    }

    @Override
    protected Object determineCurrentLookupKey() {
        String server = ServerContextHolder.get();
        return server == null || server.isBlank() ? defaultKey : server;
    }
}
