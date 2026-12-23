package com.example.data.network

import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient

/**
 * Shared OkHttp foundation so all network clients across Main App, IPTV-Suite,
 * Android TV Light, Cast, Radio, and Coil reuse a single ConnectionPool and Dispatcher
 * instead of spawning 20+ independent thread pools and TLS sessions.
 */
object SharedHttpClients {

    private val sharedDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 96
        maxRequestsPerHost = 16
    }

    private val sharedConnectionPool: ConnectionPool = ConnectionPool(
        maxIdleConnections = 24,
        keepAliveDuration = 5,
        timeUnit = TimeUnit.MINUTES
    )

    val baseClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(sharedDispatcher)
        .connectionPool(sharedConnectionPool)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val syncDispatcher: Dispatcher = Dispatcher().apply {
        maxRequests = 48
        maxRequestsPerHost = 24
    }

    val syncClient: OkHttpClient = baseClient.newBuilder()
        .dispatcher(syncDispatcher)
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    val coilClient: OkHttpClient = baseClient.newBuilder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(18, TimeUnit.SECONDS)
        .build()

    fun newBuilder(): OkHttpClient.Builder = baseClient.newBuilder()

    fun newSyncBuilder(): OkHttpClient.Builder = syncClient.newBuilder()
}
