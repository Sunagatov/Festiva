package com.festiva;

import org.testcontainers.containers.MongoDBContainer;

/** One disposable replica set per test JVM. Ryuk removes it when the JVM exits. */
public final class MongoFixture {
    public static final MongoDBContainer MONGO = new MongoDBContainer("mongo:7.0");

    static {
        MONGO.start();
    }

    private MongoFixture() {}
}
