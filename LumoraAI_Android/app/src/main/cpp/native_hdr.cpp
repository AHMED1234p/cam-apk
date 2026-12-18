#include <jni.h>
#include <cstdint>
#include <vector>
#include <limits>

extern "C"
JNIEXPORT jbyteArray JNICALL
Java_com_lumora_ai_processing_NativeHdrBridge_nativeAverageI420(
    JNIEnv* env,
    jobject,
    jobjectArray frames,
    jint width,
    jint height
) {
    if (frames == nullptr || width <= 0 || height <= 0) return nullptr;

    const jsize count = env->GetArrayLength(frames);
    if (count < 2 || count > 15) return nullptr;

    const uint64_t ySize = static_cast<uint64_t>(width) * height;
    const uint64_t chromaSize =
        static_cast<uint64_t>((width + 1) / 2) * ((height + 1) / 2);
    const uint64_t totalSize = ySize + 2 * chromaSize;

    if (totalSize == 0 ||
        totalSize > static_cast<uint64_t>(std::numeric_limits<jsize>::max())) {
        return nullptr;
    }

    std::vector<uint64_t> accum(static_cast<size_t>(totalSize), 0);
    std::vector<jbyte> input(static_cast<size_t>(totalSize));

    for (jsize frameIndex = 0; frameIndex < count; ++frameIndex) {
        auto frame = static_cast<jbyteArray>(env->GetObjectArrayElement(frames, frameIndex));
        if (frame == nullptr) return nullptr;

        const jsize length = env->GetArrayLength(frame);
        if (static_cast<uint64_t>(length) != totalSize) {
            env->DeleteLocalRef(frame);
            return nullptr;
        }

        env->GetByteArrayRegion(frame, 0, length, input.data());
        env->DeleteLocalRef(frame);
        if (env->ExceptionCheck()) return nullptr;

        for (uint64_t i = 0; i < totalSize; ++i) {
            accum[static_cast<size_t>(i)] +=
                static_cast<uint8_t>(input[static_cast<size_t>(i)]);
        }
    }

    std::vector<jbyte> output(static_cast<size_t>(totalSize));
    for (uint64_t i = 0; i < totalSize; ++i) {
        const uint8_t value = static_cast<uint8_t>(
            accum[static_cast<size_t>(i)] / static_cast<uint64_t>(count)
        );
        output[static_cast<size_t>(i)] = static_cast<jbyte>(value);
    }

    jbyteArray result = env->NewByteArray(static_cast<jsize>(totalSize));
    if (result == nullptr) return nullptr;

    env->SetByteArrayRegion(
        result, 0, static_cast<jsize>(totalSize), output.data()
    );
    return result;
}
