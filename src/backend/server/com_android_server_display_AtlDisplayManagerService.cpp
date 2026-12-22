#include <algorithm>
#include <vector>

#include "host.h"
#include "backend_state.h"

namespace {

constexpr int hdr_type_hdr10 = 2;
constexpr int hdr_type_hlg = 3;
constexpr int hdr_type_hdr10_plus = 4;
constexpr float invalid_luminance = -1;

struct Mode {
	int width;
	int height;
	float refresh_rate;
};

struct Panel {
	std::vector<Mode> modes;
	int active = 0;
	std::vector<int> hdr_types;
	float max_luminance = invalid_luminance;
};

// The TV sets the panel rate from the video stream (directvideosink calls avoc_set_resolution_v21); each mode is its own group.
const float refresh_rates[] = {24, 25, 30, 50, 60};

Panel &panel()
{
	static Panel &panel = *[] {
		auto *p = new Panel;
		atltv_panel info{1920, 1080, false, false, 0};
		// The TV has no HLG key; its HDR video path takes HLG with HDR10.
		bool hlg = false;
		if (atltv_panel_info(&info)) {
			hlg = info.hdr;
		} else {
			info.hdr = true;
			info.nits = 1000;
			LOG("display: no libcapi-system-info, a 1080p TV with HDR10 stands in");
		}
		for (float rate : refresh_rates) {
			if (rate == 60)
				p->active = static_cast<int>(p->modes.size());
			p->modes.push_back({info.width, info.height, rate});
		}
		if (info.hdr)
			p->hdr_types.push_back(hdr_type_hdr10);
		if (hlg)
			p->hdr_types.push_back(hdr_type_hlg);
		if (info.hdr && info.hdr10_plus)
			p->hdr_types.push_back(hdr_type_hdr10_plus);
		if (info.hdr && info.nits > 0)
			p->max_luminance = static_cast<float>(info.nits);
		return p;
	}();
	return panel;
}

jfloatArray float_array(JNIEnv *env, const std::vector<float> &values)
{
	jfloatArray array = env->NewFloatArray(static_cast<jsize>(values.size()));
	env->SetFloatArrayRegion(array, 0, static_cast<jsize>(values.size()), values.data());
	return array;
}

}

bool display_hdr()
{
	return !panel().hdr_types.empty();
}

bool display_hdr10_plus()
{
	const auto &types = panel().hdr_types;
	return std::find(types.begin(), types.end(), hdr_type_hdr10_plus) != types.end();
}

EXPORT jintArray Java_com_android_server_display_AtlDisplayManagerService_nativeGetSize(JNIEnv *env, jclass)
{
	const jint size[] = {backend.host->width, backend.host->height};
	jintArray array = env->NewIntArray(2);
	env->SetIntArrayRegion(array, 0, 2, size);
	return array;
}

EXPORT jfloatArray Java_com_android_server_display_AtlDisplayManagerService_nativeGetModes(JNIEnv *env, jclass)
{
	std::vector<float> values;
	const auto &modes = panel().modes;
	for (size_t i = 0; i < modes.size(); i++) {
		values.push_back(static_cast<float>(modes[i].width));
		values.push_back(static_cast<float>(modes[i].height));
		values.push_back(modes[i].refresh_rate);
		values.push_back(static_cast<float>(i));
	}
	return float_array(env, values);
}

EXPORT jint Java_com_android_server_display_AtlDisplayManagerService_nativeGetActiveMode(JNIEnv *, jclass)
{
	return panel().active;
}

EXPORT jfloatArray Java_com_android_server_display_AtlDisplayManagerService_nativeGetHdrCapabilities(JNIEnv *env, jclass)
{
	const Panel &p = panel();
	std::vector<float> values = {p.max_luminance, invalid_luminance, invalid_luminance};
	for (int type : p.hdr_types)
		values.push_back(static_cast<float>(type));
	return float_array(env, values);
}

EXPORT jint Java_com_android_server_display_AtlDisplayManagerService_nativeSetActiveMode(JNIEnv *, jclass, jint index)
{
	Panel &p = panel();
	if (index < 0 || index >= static_cast<jint>(p.modes.size()))
		return p.active;
	p.active = index;
	const Mode &mode = p.modes[index];
	LOG("display: active mode %dx%d@%g", mode.width, mode.height, mode.refresh_rate);
	return p.active;
}
