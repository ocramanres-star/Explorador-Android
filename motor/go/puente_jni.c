#include <jni.h>
#include <stdlib.h>
#include <string.h>

#include "_cgo_export.h"

static char *texto(JNIEnv *entorno, jbyteArray bytes) {
    jsize largo = (*entorno)->GetArrayLength(entorno, bytes);
    char *copia = malloc((size_t) largo + 1);
    if (copia == NULL) return NULL;
    (*entorno)->GetByteArrayRegion(entorno, bytes, 0, largo, (jbyte *) copia);
    copia[largo] = 0;
    return copia;
}

JNIEXPORT jbyteArray JNICALL
Java_app_explorador_nube_Motor_llamar(JNIEnv *entorno, jobject motor, jbyteArray orden, jbyteArray datos) {
    (void) motor;
    char *que = texto(entorno, orden);
    char *con = texto(entorno, datos);
    char *respuesta = que == NULL || con == NULL ? NULL : motorPedir(que, con);
    free(que);
    free(con);
    if (respuesta == NULL) return NULL;
    jsize largo = (jsize) strlen(respuesta);
    jbyteArray bytes = (*entorno)->NewByteArray(entorno, largo);
    if (bytes != NULL) (*entorno)->SetByteArrayRegion(entorno, bytes, 0, largo, (const jbyte *) respuesta);
    free(respuesta);
    return bytes;
}
