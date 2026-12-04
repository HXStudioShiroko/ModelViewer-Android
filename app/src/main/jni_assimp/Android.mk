LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := modelnative
LOCAL_SRC_FILES := assimp_jni.cpp
LOCAL_CPP_FEATURES := exceptions
LOCAL_CPPFLAGS := -std=c++14
LOCAL_C_INCLUDES := E:/AB/tools/assimp/assimp-master/include E:/AB/tools/assimp-build-x86_64/include
LOCAL_LDLIBS := -L$(ASSIMP_LIB_DIR) -lassimp -llog
LOCAL_LDFLAGS := -Wl,-rpath-link,$(ASSIMP_LIB_DIR)
include $(BUILD_SHARED_LIBRARY)
