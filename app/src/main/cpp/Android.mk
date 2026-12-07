LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := slimecore
LOCAL_SRC_FILES := \
    jni_biome.cpp \
    jni_cachegen.cpp \
    cubiomes-bedrock/generator.c \
    cubiomes-bedrock/layers.c \
    cubiomes-bedrock/biomenoise.c \
    cubiomes-bedrock/noise.c \
    cubiomes-bedrock/biomes.c \
    cubiomes-bedrock/mt.c
LOCAL_C_INCLUDES := $(LOCAL_PATH)/cubiomes-bedrock
LOCAL_CFLAGS := -fwrapv -fvisibility=hidden
LOCAL_CPPFLAGS := -std=c++17
LOCAL_LDLIBS := -landroid -llog -lm
include $(BUILD_SHARED_LIBRARY)
