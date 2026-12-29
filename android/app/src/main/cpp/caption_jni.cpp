// CaptionNative.kt's way in. Nothing thrown here ever reaches Java: a failure is 0 or null.
#include <jni.h>

#include "caption_engine.h"

using captions::Engine;

static Engine *engine(jlong h)
{
	return reinterpret_cast<Engine *>(h);
}

extern "C" {

JNIEXPORT jlong JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativeOpen(JNIEnv *env, jobject,
										       jstring model, jstring vad,
										       jint threads)
{
	const char *m = env->GetStringUTFChars(model, nullptr);
	const char *v = env->GetStringUTFChars(vad, nullptr);
	Engine *e = nullptr;
	if (m && v) {
		try {
			e = captions::open(m, v, threads);
		} catch (...) {
			e = nullptr;
		}
	}
	if (m)
		env->ReleaseStringUTFChars(model, m);
	if (v)
		env->ReleaseStringUTFChars(vad, v);
	return reinterpret_cast<jlong>(e);
}

JNIEXPORT void JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativeClose(JNIEnv *, jobject, jlong h)
{
	try {
		captions::close(engine(h));
	} catch (...) {
	}
}

JNIEXPORT void JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativeStopping(JNIEnv *, jobject, jlong h,
											  jboolean stop)
{
	if (h)
		engine(h)->stopping.store(stop);
}

JNIEXPORT void JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativeThreads(JNIEnv *, jobject, jlong h,
											 jint threads)
{
	if (h)
		engine(h)->threads = threads;
}

JNIEXPORT jint JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativePercent(JNIEnv *, jobject, jlong h)
{
	return h ? engine(h)->percent.load() : 0;
}

JNIEXPORT jfloatArray JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativeSpeech(JNIEnv *env, jobject,
											       jlong h,
											       jfloatArray samples,
											       jint n)
{
	if (!h || n > env->GetArrayLength(samples))
		return nullptr;
	jfloat *s = env->GetFloatArrayElements(samples, nullptr);
	if (!s)
		return nullptr;
	std::vector<float> found;
	bool ok = false;
	try {
		ok = captions::speech(engine(h), s, n, found);
	} catch (...) {
		ok = false;
	}
	env->ReleaseFloatArrayElements(samples, s, JNI_ABORT);
	if (!ok)
		return nullptr;
	jfloatArray out = env->NewFloatArray(static_cast<jsize>(found.size()));
	if (out)
		env->SetFloatArrayRegion(out, 0, static_cast<jsize>(found.size()), found.data());
	return out;
}

JNIEXPORT jbyteArray JNICALL Java_dev_sharptalons_obsdirector_core_CaptionNative_nativeTranscribe(
	JNIEnv *env, jobject, jlong h, jfloatArray samples, jint n, jstring language)
{
	if (!h || n > env->GetArrayLength(samples))
		return nullptr;
	const char *lang = env->GetStringUTFChars(language, nullptr);
	jfloat *s = lang ? env->GetFloatArrayElements(samples, nullptr) : nullptr;
	std::vector<uint8_t> found;
	bool ok = false;
	if (s) {
		try {
			ok = captions::transcribe(engine(h), s, n, lang, found);
		} catch (...) {
			ok = false;
		}
		env->ReleaseFloatArrayElements(samples, s, JNI_ABORT);
	}
	if (lang)
		env->ReleaseStringUTFChars(language, lang);
	if (!ok)
		return nullptr;
	jbyteArray out = env->NewByteArray(static_cast<jsize>(found.size()));
	if (out)
		env->SetByteArrayRegion(out, 0, static_cast<jsize>(found.size()),
					reinterpret_cast<const jbyte *>(found.data()));
	return out;
}

} // extern "C"
