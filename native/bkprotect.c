// Сервер protect-path для ByeDPI: принимает файловые дескрипторы сокетов от libciadpi.so
// (SCM_RIGHTS через AF_UNIX) и вызывает VpnService.protect(fd), чтобы исходящие соединения
// ByeDPI шли мимо VPN-туннеля. Аналог protect_path из hev-socks5-tunnel.
#include <jni.h>
#include <android/log.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
#include <pthread.h>
#include <string.h>
#include <errno.h>
#include <stdbool.h>
#include <stddef.h>

#define TAG "BkProtect"

static JavaVM *g_vm = NULL;
static jobject g_service = NULL;
static jmethodID g_protect = NULL;
static int g_server_fd = -1;
static volatile bool g_running = false;
static pthread_t g_thread;
static char g_path[256];

static void *protect_loop(void *arg) {
    (void) arg;
    JNIEnv *env = NULL;
    if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) {
        return NULL;
    }
    int logged_accept_err = 0;
    while (g_running) {
        int c = accept(g_server_fd, NULL, NULL);
        if (c < 0) {
            if (errno == EINTR) continue;
            if (logged_accept_err < 3) {
                __android_log_print(ANDROID_LOG_WARN, "BkProtect", "accept failed errno=%d running=%d", errno, (int) g_running);
                logged_accept_err++;
            }
            break;
        }
        char buf[64];
        struct iovec io;
        io.iov_base = buf;
        io.iov_len = sizeof(buf);
        char cbuf[CMSG_SPACE(sizeof(int))];
        memset(cbuf, 0, sizeof(cbuf));
        struct msghdr msg;
        memset(&msg, 0, sizeof(msg));
        msg.msg_iov = &io;
        msg.msg_iovlen = 1;
        msg.msg_control = cbuf;
        msg.msg_controllen = sizeof(cbuf);
        ssize_t n = recvmsg(c, &msg, 0);
        int fd = -1;
        if (n > 0) {
            struct cmsghdr *cm = CMSG_FIRSTHDR(&msg);
            if (cm && cm->cmsg_level == SOL_SOCKET && cm->cmsg_type == SCM_RIGHTS) {
                memcpy(&fd, CMSG_DATA(cm), sizeof(int));
            }
        }
        if (fd >= 0) {
            jboolean ok = JNI_FALSE;
            if (g_service != NULL && g_protect != NULL) {
                ok = (*env)->CallBooleanMethod(env, g_service, g_protect, fd);
                if ((*env)->ExceptionCheck(env)) {
                    (*env)->ExceptionClear(env);
                    __android_log_print(ANDROID_LOG_WARN, "BkProtect", "protect(fd=%d) threw", fd);
                }
            }
            __android_log_print(ANDROID_LOG_INFO, "BkProtect", "protect(fd=%d) -> %d", fd, (int) ok);
            ssize_t ignored = send(c, "1", 1, MSG_NOSIGNAL);
            (void) ignored;
        } else {
            __android_log_print(ANDROID_LOG_WARN, "BkProtect", "recvmsg n=%zd fd=%d errno=%d", (ssize_t) n, fd, errno);
        }
        close(c);
    }
    (*g_vm)->DetachCurrentThread(g_vm);
    return NULL;
}

JNIEXPORT jboolean JNICALL
Java_com_terir66_bypasskit_vpn_ProtectServer_nativeStart(JNIEnv *env, jclass cls, jobject serviceObj, jstring path) {
    (void) cls;
    if (g_running) return JNI_TRUE;
    if (g_vm == NULL) {
        if ((*env)->GetJavaVM(env, &g_vm) != JNI_OK) return JNI_FALSE;
    }
    jclass sc = (*env)->GetObjectClass(env, serviceObj);
    g_protect = (*env)->GetMethodID(env, sc, "protect", "(I)Z");
    if (g_protect == NULL) return JNI_FALSE;
    g_service = (*env)->NewGlobalRef(env, serviceObj);
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return JNI_FALSE;
    unlink(p);
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0) {
        (*env)->ReleaseStringUTFChars(env, path, p);
        return JNI_FALSE;
    }
    struct sockaddr_un sa;
    memset(&sa, 0, sizeof(sa));
    sa.sun_family = AF_UNIX;
    strncpy(sa.sun_path, p, sizeof(sa.sun_path) - 1);
    strncpy(g_path, p, sizeof(g_path) - 1);
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (bind(fd, (struct sockaddr *) &sa, sizeof(sa)) < 0) {
        __android_log_print(ANDROID_LOG_WARN, "BkProtect", "bind(%s) failed errno=%d", g_path, errno);
        close(fd);
        return JNI_FALSE;
    }
    if (listen(fd, 16) < 0) {
        __android_log_print(ANDROID_LOG_WARN, "BkProtect", "listen(%s) failed errno=%d", g_path, errno);
        close(fd);
        return JNI_FALSE;
    }
    __android_log_print(ANDROID_LOG_INFO, "BkProtect", "listening on %s", g_path);
    g_server_fd = fd;
    g_running = true;
    if (pthread_create(&g_thread, NULL, protect_loop, NULL) != 0) {
        g_running = false;
        close(fd);
        g_server_fd = -1;
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_terir66_bypasskit_vpn_ProtectServer_nativeStop(JNIEnv *env, jclass cls) {
    (void) cls;
    if (!g_running) return;
    g_running = false;
    if (g_server_fd >= 0) {
        shutdown(g_server_fd, SHUT_RDWR);
        close(g_server_fd);
        g_server_fd = -1;
    }
    pthread_join(g_thread, NULL);
    if (g_path[0] != 0) {
        unlink(g_path);
        g_path[0] = 0;
    }
    if (g_service != NULL) {
        (*env)->DeleteGlobalRef(env, g_service);
        g_service = NULL;
    }
}
