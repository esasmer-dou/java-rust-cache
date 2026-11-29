#include <jni.h>

/* Test-only fixtures: no Redis I/O, threads, runtime, or real rust_hyper state. */
#ifndef TEST_REDIS_ABI
#define TEST_REDIS_ABI 0
#endif
#ifndef TEST_LEGACY_CONSTRUCTOR
#define TEST_LEGACY_CONSTRUCTOR 0
#endif

JNIEXPORT jint JNICALL Java_redis_loader_fixture_marker(JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    return 1;
}

#if TEST_REDIS_ABI > 0
JNIEXPORT jint JNICALL
Java_com_reactor_rust_cache_internal_nativebridge_NativeRedisBridge_nativeAbiVersion(
        JNIEnv *env, jclass type) {
    (void)env;
    (void)type;
    return TEST_REDIS_ABI;
}
#endif

#if TEST_LEGACY_CONSTRUCTOR
JNIEXPORT jint JNICALL
Java_com_reactor_rust_cache_internal_nativebridge_NativeRedisBridge_nativeCreateClient(
        JNIEnv *env, jclass type, jstring host, jint port, jstring username,
        jstring password, jint database, jint connect_timeout, jint read_timeout,
        jint write_timeout, jint read_connections, jint write_connections,
        jint max_read_inflight, jint max_write_inflight, jint max_response_bytes) {
    (void)env;
    (void)type;
    (void)host;
    (void)port;
    (void)username;
    (void)password;
    (void)database;
    (void)connect_timeout;
    (void)read_timeout;
    (void)write_timeout;
    (void)read_connections;
    (void)write_connections;
    (void)max_read_inflight;
    (void)max_write_inflight;
    (void)max_response_bytes;
    return 73;
}
#endif
