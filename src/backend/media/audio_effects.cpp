#ifdef ATLTV_FFMPEG_DIR
extern "C" {
}
#endif
#include "media/audio_effects.h"

namespace media_impl __attribute__((visibility("hidden"))) {

// On the heap, so that no destructor runs at exit while a writer thread still uses them.
std::mutex &effects_mutex = *new std::mutex;

std::map<int, std::shared_ptr<const EffectConfig>> &effects = *new std::map<int, std::shared_ptr<const EffectConfig>>;

uint64_t effects_version = 0;

// RBJ audio EQ cookbook filters.
Biquad peaking(double rate, double f0, double q, double db)
{
	double a = std::pow(10.0, db / 40), w0 = 2 * effect_pi * f0 / rate, alpha = std::sin(w0) / (2 * q), c = std::cos(w0);
	double a0 = 1 + alpha / a;
	Biquad f;
	f.b0 = (1 + alpha * a) / a0;
	f.b1 = -2 * c / a0;
	f.b2 = (1 - alpha * a) / a0;
	f.a1 = -2 * c / a0;
	f.a2 = (1 - alpha / a) / a0;
	return f;
}

Biquad bandpass(double rate, double f0, double q)
{
	double w0 = 2 * effect_pi * f0 / rate, alpha = std::sin(w0) / (2 * q), c = std::cos(w0);
	double a0 = 1 + alpha;
	Biquad f;
	f.b0 = alpha / a0;
	f.b1 = 0;
	f.b2 = -alpha / a0;
	f.a1 = -2 * c / a0;
	f.a2 = (1 - alpha) / a0;
	return f;
}

double smoothing(double ms, int rate) { return ms > 0 ? std::exp(-1000.0 / (ms * rate)) : 0; }

double level_db(double env) { return 20 * std::log10(std::max(env, 1e-9) / 32768); }

double db_gain(double db) { return std::pow(10.0, db / 20); }

// A band of a DynamicsProcessing stage covers the frequencies from the cutoff of the band before up to its own cutoff.
bool dp_band(double rate, double low, double high, double &center, double &q)
{
	low = std::max(low, 20.0);
	high = std::min(high, rate * 0.45);
	if (high <= low)
		return false;
	center = std::sqrt(low * high);
	q = std::clamp(center / (high - low), 0.25, 8.0);
	return true;
}

EffectState build_effect(const EffectConfig &config, int rate, int channels)
{
	EffectState s;
	s.version = config.version;
	s.rate = rate;
	s.channels = channels;
	const std::vector<float> &v = config.values;
	s.kind = (int)v[0];
	size_t i = 3;
	auto next = [&] { return i < v.size() ? (double)v[i++] : 0.0; };
	if (s.kind == 1) {
		std::vector<Biquad> bands;
		int count = (int)v[2];
		for (int b = 0; b < count; b++) {
			double f0 = next(), db = next();
			if (db != 0 && f0 < rate * 0.45)
				bands.push_back(peaking(rate, f0, 0.96, db));
		}
		s.eq.assign(channels, bands);
	} else if (s.kind == 2) {
		int config_channels = std::max((int)v[2], 1);
		std::vector<DpChannel> parsed(config_channels);
		for (DpChannel &c : parsed) {
			c.input_gain = db_gain(next());
			for (int stage = 0; stage < 3; stage++) {
				bool on = next() != 0;
				int count = (int)next();
				double low = 0;
				for (int b = 0; b < count; b++) {
					bool enabled = next() != 0;
					double cutoff = next(), center, q;
					bool valid = dp_band(rate, low, cutoff, center, q);
					low = cutoff;
					if (stage == 1) {
						MbcBand m;
						m.env.attack = smoothing(next(), rate);
						m.env.release = smoothing(next(), rate);
						m.ratio = std::max(next(), 1.0);
						m.threshold = next();
						m.knee = next();
						m.gate = next();
						m.expander = std::max(next(), 1.0);
						m.pre_gain = next();
						m.post_gain = next();
						bool active = m.ratio != 1 || m.expander != 1 || m.pre_gain != 0 || m.post_gain != 0;
						if (on && enabled && valid && active) {
							m.filter = bandpass(rate, center, q);
							c.mbc.push_back(m);
						}
					} else {
						double db = next();
						if (on && enabled && valid && db != 0)
							(stage == 0 ? c.pre : c.post).push_back(peaking(rate, center, q, db));
					}
				}
			}
			c.limiter = next() != 0;
			c.link = (int)next();
			c.env.attack = smoothing(next(), rate);
			c.env.release = smoothing(next(), rate);
			c.ratio = std::max(next(), 1.0);
			c.threshold = next();
			c.post_gain = db_gain(next());
		}
		for (int ch = 0; ch < channels; ch++)
			s.dp.push_back(parsed[std::min(ch, config_channels - 1)]);
	} else if (s.kind == 3) {
		s.gain = std::pow(10.0f, v[2] / 2000.0f);
		s.loudness.init(s.gain, (float)rate);
	}
	return s;
}

double compress(double level, double threshold, double ratio)
{
	return level > threshold ? threshold + (level - threshold) / ratio - level : 0;
}

void run_dynamics(EffectState &s, float *pcm, int frames)
{
	int channels = s.channels;
	std::vector<double> peaks(channels);
	for (int f = 0; f < frames; f++) {
		float *frame = pcm + (size_t)f * channels;
		for (int ch = 0; ch < channels; ch++) {
			DpChannel &c = s.dp[ch];
			double x = frame[ch] * c.input_gain;
			for (Biquad &b : c.pre)
				x = b.run(x);
			double sum = x;
			for (MbcBand &m : c.mbc) {
				double band = m.filter.run(x);
				double level = level_db(m.env.run(std::abs(band))) + m.pre_gain;
				double db = m.pre_gain + compress(level, m.threshold, m.ratio) + m.post_gain;
				if (level < m.gate)
					db -= (m.gate - level) * (m.expander - 1);
				sum += band * (db_gain(db) - 1);
			}
			x = sum;
			for (Biquad &b : c.post)
				x = b.run(x);
			frame[ch] = (float)x;
			peaks[ch] = c.limiter ? c.env.run(std::abs(x)) : 0;
		}
		for (int ch = 0; ch < channels; ch++) {
			DpChannel &c = s.dp[ch];
			if (!c.limiter)
				continue;
			double peak = 0;
			for (int other = 0; other < channels; other++)
				if (s.dp[other].limiter && s.dp[other].link == c.link)
					peak = std::max(peak, peaks[other]);
			frame[ch] = (float)(frame[ch] * db_gain(compress(level_db(peak), c.threshold, c.ratio)) * c.post_gain);
		}
	}
}

void run_effect(EffectState &s, float *pcm, int frames)
{
	int channels = s.channels;
	if (s.kind == 1) {
		for (int ch = 0; ch < channels; ch++)
			for (Biquad &b : s.eq[ch])
				for (int f = 0; f < frames; f++)
					pcm[(size_t)f * channels + ch] = (float)b.run(pcm[(size_t)f * channels + ch]);
	} else if (s.kind == 2) {
		run_dynamics(s, pcm, frames);
	} else if (s.kind == 3) {
		// As EffectLoudnessEnhancer: the gain goes on the input of the compressor, one frame of at most two channels at a time.
		for (size_t i = 0; i < (size_t)frames * channels; i++)
			pcm[i] *= s.gain;
		for (int f = 0; f < frames; f++)
			for (int ch = 0; ch < channels; ch += 2)
				s.loudness.compress(pcm + (size_t)f * channels + ch, std::min(channels - ch, 2));
	}
}

void apply_effects(TrackEffects &fx, int session, int rate, int16_t *pcm, int frames, int channels)
{
	std::vector<std::pair<int, std::shared_ptr<const EffectConfig>>> active;
	{
		std::lock_guard lock(effects_mutex);
		for (auto &[id, config] : effects)
			if ((config->session == session || config->session == 0) && config->values.size() >= 3 && config->values[1] != 0)
				active.emplace_back(id, config);
		// Session 0 is the output mix, so its effects run after the effects of the track.
		std::stable_partition(active.begin(), active.end(), [](auto &a) { return a.second->session != 0; });
	}
	std::lock_guard lock(fx.mutex);
	if (active.size() != fx.logged) {
		fx.logged = active.size();
		LOG("media: %zu audio effects on session %d", active.size(), session);
	}
	for (auto it = fx.states.begin(); it != fx.states.end();) {
		bool keep = false;
		for (auto &a : active)
			keep |= a.first == it->first;
		it = keep ? std::next(it) : fx.states.erase(it);
	}
	if (active.empty() || frames <= 0 || channels <= 0)
		return;
	std::vector<float> buffer(pcm, pcm + (size_t)frames * channels);
	for (auto &[id, config] : active) {
		auto it = fx.states.find(id);
		if (it == fx.states.end() || it->second.version != config->version || it->second.rate != rate || it->second.channels != channels)
			it = fx.states.insert_or_assign(id, build_effect(*config, rate, channels)).first;
		run_effect(it->second, buffer.data(), frames);
	}
	for (size_t i = 0; i < buffer.size(); i++)
		pcm[i] = (int16_t)std::lround(std::clamp(buffer[i], -32768.f, 32767.f));
}

}
