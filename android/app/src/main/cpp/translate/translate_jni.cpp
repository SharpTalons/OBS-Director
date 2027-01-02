// JNI face of the translator, for dev.sharptalons.obsdirector.core.TranslateNative. Strings cross as UTF-8 byte
// arrays: JNI's "modified UTF-8" mangles characters beyond U+FFFF.
#include <jni.h>

#include <cstdio>
#include <mutex>
#include <new>
#include <string>

#ifdef __ANDROID__
#include <android/log.h>
#endif

#include "translate_engine.h"

namespace {
std::mutex lock;
// why the last open or translate failed, for the app to say: "memory", or the engine's words
std::string why;

std::string str(JNIEnv *env, jbyteArray a)
{
	std::string s(env->GetArrayLength(a), '\0');
	if (!s.empty()) {
		env->GetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<jbyte *>(&s[0]));
	}
	return s;
}

void warn(const char *what)
{
#ifdef __ANDROID__
	__android_log_print(ANDROID_LOG_WARN, "translate", "%s", what);
#else
	std::fprintf(stderr, "translate: %s\n", what);
#endif
}

void put(std::string &out, uint32_t v)
{
	for (int i = 0; i < 4; i++) {
		out.push_back(static_cast<char>((v >> (8 * i)) & 255));
	}
}
} // namespace

#define FN(ret, name) \
	extern "C" JNIEXPORT ret JNICALL Java_dev_sharptalons_obsdirector_core_TranslateNative_##name

// 0 when a model can't be read or there isn't the memory
FN(jlong, nativeOpen)(JNIEnv *env, jobject, jbyteArray first, jbyteArray second)
{
	std::lock_guard<std::mutex> g(lock);
	why.clear();
	try {
		return reinterpret_cast<jlong>(new obsd::Engine(str(env, first), str(env, second)));
	} catch (const std::bad_alloc &) {
		why = "memory";
		return 0;
	} catch (const std::exception &e) {
		warn(e.what());
		why = e.what();
		return 0;
	}
}

// how many pairs (4 bytes, little end first), the pairs, then the translated text; null when it failed
FN(jbyteArray, nativeTranslate)(JNIEnv *env, jobject, jlong handle, jbyteArray text)
{
	std::lock_guard<std::mutex> g(lock);
	why.clear();
	try {
		obsd::Translation t = reinterpret_cast<obsd::Engine *>(handle)->translate(str(env, text));
		std::string out;
		put(out, static_cast<uint32_t>(t.align.size()));
		for (const auto &pair : t.align) {
			put(out, pair.first);
			put(out, pair.second);
		}
		out += t.text;
		jbyteArray r = env->NewByteArray(static_cast<jsize>(out.size()));
		if (r) {
			env->SetByteArrayRegion(r, 0, static_cast<jsize>(out.size()),
						reinterpret_cast<const jbyte *>(out.data()));
		}
		return r;
	} catch (const std::bad_alloc &) {
		why = "memory";
		return nullptr;
	} catch (const std::exception &e) {
		warn(e.what());
		why = e.what();
		return nullptr;
	}
}

FN(jbyteArray, nativeWhy)(JNIEnv *env, jobject)
{
	std::lock_guard<std::mutex> g(lock);
	jbyteArray r = env->NewByteArray(static_cast<jsize>(why.size()));
	if (r && !why.empty()) {
		env->SetByteArrayRegion(r, 0, static_cast<jsize>(why.size()),
					reinterpret_cast<const jbyte *>(why.data()));
	}
	return r;
}

FN(void, nativeClose)(JNIEnv *, jobject, jlong handle)
{
	std::lock_guard<std::mutex> g(lock);
	delete reinterpret_cast<obsd::Engine *>(handle);
}
