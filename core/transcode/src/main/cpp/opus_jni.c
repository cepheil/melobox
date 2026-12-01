// JNI bridge to the libopus encoder: create, encode one 20 ms frame of float PCM, destroy.
#include <jni.h>
#include <stdint.h>
#include <opus.h>

JNIEXPORT jlong JNICALL
Java_app_melobox_transcode_OpusEncoder_nativeCreate(JNIEnv *env, jclass cls, jint channels, jint bitrate) {
    int err = 0;
    OpusEncoder *enc = opus_encoder_create(48000, channels, OPUS_APPLICATION_AUDIO, &err);
    if (err != OPUS_OK || enc == NULL) return 0;
    opus_encoder_ctl(enc, OPUS_SET_BITRATE(bitrate));
    opus_encoder_ctl(enc, OPUS_SET_VBR(1));
    opus_encoder_ctl(enc, OPUS_SET_VBR_CONSTRAINT(0));
    opus_encoder_ctl(enc, OPUS_SET_COMPLEXITY(10));
    opus_encoder_ctl(enc, OPUS_SET_SIGNAL(OPUS_SIGNAL_MUSIC));
    return (jlong) (intptr_t) enc;
}

JNIEXPORT jint JNICALL
Java_app_melobox_transcode_OpusEncoder_nativeLookahead(JNIEnv *env, jclass cls, jlong handle) {
    opus_int32 lookahead = 0;
    opus_encoder_ctl((OpusEncoder *) (intptr_t) handle, OPUS_GET_LOOKAHEAD(&lookahead));
    return lookahead;
}

// Returns the packet length, or a negative libopus error code.
JNIEXPORT jint JNICALL
Java_app_melobox_transcode_OpusEncoder_nativeEncode(JNIEnv *env, jclass cls, jlong handle,
                                                    jfloatArray pcm, jint frameSize, jbyteArray out) {
    jfloat *in = (*env)->GetPrimitiveArrayCritical(env, pcm, NULL);
    jbyte *dst = (*env)->GetPrimitiveArrayCritical(env, out, NULL);
    jsize cap = (*env)->GetArrayLength(env, out);
    int n = opus_encode_float((OpusEncoder *) (intptr_t) handle, in, frameSize, (unsigned char *) dst, cap);
    (*env)->ReleasePrimitiveArrayCritical(env, out, dst, 0);
    (*env)->ReleasePrimitiveArrayCritical(env, pcm, in, JNI_ABORT);
    return n;
}

JNIEXPORT void JNICALL
Java_app_melobox_transcode_OpusEncoder_nativeDestroy(JNIEnv *env, jclass cls, jlong handle) {
    if (handle != 0) opus_encoder_destroy((OpusEncoder *) (intptr_t) handle);
}

JNIEXPORT jstring JNICALL
Java_app_melobox_transcode_OpusEncoder_nativeVersion(JNIEnv *env, jclass cls) {
    return (*env)->NewStringUTF(env, opus_get_version_string());
}
