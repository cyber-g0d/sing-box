LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)

LOCAL_MODULE := tunlauncher
LOCAL_SRC_FILES := tunlauncher.c
LOCAL_LDLIBS := -llog

include $(BUILD_SHARED_LIBRARY)
