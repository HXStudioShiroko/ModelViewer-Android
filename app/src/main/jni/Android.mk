LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := fbxviewer
LOCAL_SRC_FILES := fbx_jni.c
LOCAL_CFLAGS := -O2 -fvisibility=hidden
LOCAL_LDLIBS := -llog
include $(BUILD_SHARED_LIBRARY)
