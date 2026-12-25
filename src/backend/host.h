#ifndef ATLTV_HOST_H
#define ATLTV_HOST_H

/* The link between the host and the backend. On the TV the host is libatl_host.so. The desktop build has desktop.c
   as the host and links an x86 build of the same library. The first part is the functions of the backend. The
   second part is the functions of the library, which play the codecs of the apps on the elementary stream player of
   the TV, give the PCM output, read media files with the metadata extractor and run the WebView on the web engine of
   the TV. The desktop build has no libesplusplayer.so, and there the library runs a player that keeps a clock and
   decodes nothing. */

#include <jni.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <sys/types.h>

#ifdef __cplusplus
extern "C" {
#endif

struct atltv_abs_info {
	int value;
	int minimum;
	int maximum;
	int fuzz;
	int flat;
	int resolution;
};

/* An evdev input device of the host, as the EVIOCGNAME, EVIOCGPHYS, EVIOCGUNIQ, EVIOCGID, EVIOCGBIT,
   EVIOCGPROP and EVIOCGABS ioctls describe its node. The backend copies it. */
struct atltv_input_device {
	int id;
	const char *name;
	const char *location;
	const char *unique_id;
	int bus;
	int vendor;
	int product;
	int version;
	/* The lines of an Android input device configuration file (.idc) for a device that the Android data has no file for, or NULL. */
	const char *configuration;
	unsigned char key_bits[96];
	unsigned char abs_bits[8];
	unsigned char rel_bits[2];
	unsigned char sw_bits[3];
	unsigned char led_bits[2];
	unsigned char ff_bits[16];
	unsigned char msc_bits[1];
	unsigned char prop_bits[4];
	struct atltv_abs_info abs[64];
};

/* The battery of the host input device id: its capacity in percent or -1 and its BatteryState status. Gives false when
   the device has no battery. */
bool atltv_input_battery(int id, int *capacity, int *status);

/* The backend fills this in before its loop starts. The host calls it from the
   thread of atltv_main, inside dispatch or input_devices. */
struct atltv_input {
	void *user;
	/* A key of the built-in keyboard, or of the virtual keyboard if there is none, by its Android key code.
	   A press of a held key is a repeat. */
	void (*key)(void *user, int android_key_code, int pressed);
	void (*touch)(void *user, int action, int x, int y);
	void (*device_added)(void *user, const struct atltv_input_device *device);
	void (*device_removed)(void *user, int id);
	/* An evdev event of the device; when_us is CLOCK_MONOTONIC, or 0 for now. The host times the key
	   repeats as the Android input dispatcher does, and gives a repeat as EV_KEY with value 2. */
	void (*device_event)(void *user, int id, long long when_us, int type, int code, int value);
};

/* The host owns the window, the EGL context and the input devices. The EGL
   context must be current on the thread that calls atltv_main. */
struct atltv_host {
	void *ctx;
	int width;
	int height;
	int fd;
	void (*prepare)(void *ctx);
	void (*dispatch)(void *ctx, int readable);
	void (*swap)(void *ctx);
	int (*should_quit)(void *ctx);
	const char *apk;
	const char *data_dir;
	const char *font_dir;
	struct atltv_input input;
	/* The tizen_resource ID of the window surface for the media players, or 0. */
	unsigned int video_surface;
	/* Called before each swap of an app that draws the window from its own GL thread, or NULL. */
	void (*app_swap)(void *ctx, void *display, void *surface);
	/* Gives each input device of the host to input.device_added, before the app starts. NULL if the host has none. */
	void (*input_devices)(void *ctx);
	/* The backend fills this in before its loop starts. The host calls it inside dispatch with 0 when another app
	   covers the window, and with 1 when the window shows again. */
	void (*visibility)(int visible);
};

/* The on-screen keyboard of the host. The backend calls it on the thread of atltv_main.
   purpose and hints are the content purpose and the content hints of Wayland text-input v1. */
struct atltv_keyboard {
	void *ctx;
	void (*show)(void *ctx, int purpose, int hints);
	void (*hide)(void *ctx);
	void (*cursor)(void *ctx, int x, int y, int width, int height);
	void (*reset)(void *ctx);
	/* The label of the Return key, a value of Ecore_IMF_Input_Panel_Return_Key_Type. NULL if the host has no label. */
	void (*return_key)(void *ctx, int type);
	/* The UTF-8 text of the field around the cursor, and the cursor as a byte offset in it. NULL if the host does not use it. */
	void (*surrounding)(void *ctx, const char *text, int cursor);
};

enum atltv_keyboard_event_kind {
	/* text replaces the preedit text. */
	ATLTV_KEYBOARD_COMMIT = 0,
	/* text is the preedit text, a is the cursor as a byte offset in text, or -1. */
	ATLTV_KEYBOARD_PREEDIT = 1,
	/* Deletes b bytes from a bytes after the cursor. */
	ATLTV_KEYBOARD_DELETE = 2,
	/* a is an X keysym, b is 1 for a press and 0 for a release. */
	ATLTV_KEYBOARD_KEY = 3,
	/* a is 1 when the panel opened and 0 when it closed. b is the top of the panel in window pixels, or 0 when the host does not know it. */
	ATLTV_KEYBOARD_PANEL = 4,
};

/* A host with an on-screen keyboard calls this before atltv_main. The backend copies the struct.
   Without it, the backend uses the input method of the runtime. */
__attribute__((visibility("default"))) void atltv_set_keyboard(const struct atltv_keyboard *keyboard);

/* A host that holds off its screen saver calls this before atltv_main. The backend calls keep_screen_on(1) when a window
   keeps the screen on, as FLAG_KEEP_SCREEN_ON does, and keep_screen_on(0) when no window keeps it on any more. */
__attribute__((visibility("default"))) void atltv_set_keep_screen_on(void (*keep_screen_on)(int on));

/* An event of the keyboard. The host calls it on the thread of atltv_main, inside dispatch. */
__attribute__((visibility("default"))) void atltv_keyboard_event(int kind, const char *text, int a, int b);

/* Runs the main activity of the APK until it finishes or the host quits.
   The VM must have the ATL class path and the -Datl.app.* options.
   If atltv_webview_used returns nonzero after the return, the app data is saved but the engine still runs,
   so the host must end the process with _exit and must not destroy the VM. */
__attribute__((visibility("default"))) int atltv_main(JNIEnv *env, struct atltv_host *host);

/* Returns nonzero after the backend started the WebView engine. */
__attribute__((visibility("default"))) int atltv_webview_used(void);

/* Logs the view tree of the current activity. Call it on the thread of atltv_main. */
__attribute__((visibility("default"))) void atltv_log_views(void);

/* The functions of the host library. */

/* A codec of android.media.MediaCodec. */
typedef struct atltv_codec atltv_codec;

/* A codec of the NDK (AMediaCodec), which feeds the same player as the Java MediaCodec. */
typedef struct atltv_ndk_codec atltv_ndk_codec;

/* The clock of an AudioTrack that follows the shared player and plays no PCM. */
typedef struct atltv_player_clock atltv_player_clock;
typedef struct atltv_audio_out atltv_audio_out;
typedef struct atltv_audio_in atltv_audio_in;
typedef struct atltv_metadata atltv_metadata;
typedef struct atltv_metadata_data atltv_metadata_data;
typedef struct atltv_sound_pool atltv_sound_pool;

typedef struct atltv_metadata_info {
	int64_t duration_ms;
	int64_t width;
	int64_t height;
	int64_t rotation;
	int64_t frames;
	double fps;
	bool video;
	bool audio;
} atltv_metadata_info;

typedef struct {
	int64_t pts_us;
	int32_t size;
	int32_t flags;
	/* The new picture size, or 0 when it is the size of the output before. */
	int32_t width;
	int32_t height;
} atltv_codec_output;

/* Gives true when the TV has a player that ATL can use. The first call takes about 130 ms on the TV. */
bool atltv_media_tv_player(void);

/* Gives false on a TV without a player that ATL can use. The desktop build has the fake player. */
bool atltv_media_codecs(void);

/* Gives true while a player shows video on the display. */
bool atltv_media_active(void);

/* Calls `picture` once with the video picture that the display shows, in about the size of the arguments. Gives false
   without a call when the TV gives no picture, for example of protected video. */
bool atltv_video_picture(int width, int height, void (*picture)(void *ctx, const uint8_t *rgba, int width, int height), void *ctx);

/* Gives NULL for a codec name that the player does not have, or when no player opens. The codec joins the player of `join`,
   a new player when `own` is set, or else the shared player. */
atltv_codec *atltv_codec_new(const char *name, const atltv_codec *join, bool own);
void atltv_codec_release(atltv_codec *codec);
void atltv_codec_set_video_format(atltv_codec *codec, int width, int height, float fps);
/* The color values and KEY_HDR_STATIC_INFO of MediaFormat. Call it after atltv_codec_set_video_format. */
void atltv_codec_set_video_color(atltv_codec *codec, int standard, int transfer, int range, const uint8_t *info, size_t size);
/* The HDR10+ data of the next frame, as PARAMETER_KEY_HDR10_PLUS_INFO of MediaCodec gives it. */
void atltv_codec_set_hdr10_plus(atltv_codec *codec, const uint8_t *data, size_t size);
/* Gives true for a codec name that the player does not have and that the TV or ATL decodes on the CPU. */
bool atltv_software_codec(const char *name);
void atltv_codec_configure_audio(atltv_codec *codec, const uint8_t *csd, size_t size, int sample_rate, int channels);
void atltv_codec_configure_video(atltv_codec *codec, const uint8_t *config, size_t size);
/* Gives 0 when the player took the packet, or 1 when the app must give it again later. NULL data is the end of the stream. */
int atltv_codec_queue(atltv_codec *codec, const uint8_t *data, size_t size, int64_t pts_us);
/* The codec configuration that an app queues as a buffer with BUFFER_FLAG_CODEC_CONFIG. */
void atltv_codec_queue_config(atltv_codec *codec, const uint8_t *data, size_t size);
/* The data of MediaCodec.CryptoInfo for a packet of the mode AES-CTR. The arrays have `count` elements. */
struct atltv_crypto {
	int32_t session;
	int32_t count;
	uint8_t key_id[16];
	uint8_t iv[16];
	const int32_t *clear;
	const int32_t *encrypted;
};

/* The codec gets encrypted packets. Call it before the configuration. */
void atltv_codec_set_secure(atltv_codec *codec);
/* As atltv_codec_queue, but it also gives a negative ATLTV_DRM_ code, and the player then did not take the packet. */
int atltv_codec_queue_secure(atltv_codec *codec, const uint8_t *data, size_t size, const struct atltv_crypto *crypto, int64_t pts_us);
bool atltv_codec_dequeue(atltv_codec *codec, atltv_codec_output *out);
/* time_ns is the time of CLOCK_MONOTONIC at which the app wants to show the frame, or 0. */
void atltv_codec_rendered(atltv_codec *codec, bool render, int64_t pts_us, int64_t time_ns);
void atltv_codec_flush(atltv_codec *codec);
int atltv_codec_error(const atltv_codec *codec);
void atltv_codec_set_visible(atltv_codec *codec, bool visible);
/* The bits: 1 prepared, 2 end of stream, 4 error, 8 seek done since the last call. */
int atltv_codec_player_state(atltv_codec *codec);
void atltv_codec_play(atltv_codec *codec, bool play);
void atltv_codec_seek(atltv_codec *codec, int64_t ms);
void atltv_codec_set_volume(atltv_codec *codec, float volume);
void atltv_codec_set_speed(atltv_codec *codec, float speed);
/* The position of a seek of the player that the codec must go to, or -1. */
int64_t atltv_codec_take_seek(atltv_codec *codec);
int64_t atltv_codec_position(atltv_codec *codec);

/* The DRM sessions of the service <prefix>.system.root.drm. A function gives 0, a negative ATLTV_DRM_ code or a positive code of
   the decryption module of the TV. Any thread can call them. */
enum {
	ATLTV_DRM_NO_KEY = -2,
	ATLTV_DRM_BAD_REQUEST = -3,
	ATLTV_DRM_UNAVAILABLE = -4,
	ATLTV_DRM_OUTPUT_NOT_ALLOWED = -5,
};
enum {
	ATLTV_DRM_MESSAGE_NEEDED,
	ATLTV_DRM_KEYS_CHANGED,
	ATLTV_DRM_LOST,
};
bool atltv_drm_supported(const uint8_t uuid[16]);
/* Gives the positive number of the session, or a negative code. */
int atltv_drm_open(const uint8_t uuid[16], int64_t group);
void atltv_drm_close(int session);
int atltv_drm_set_certificate(int session, const uint8_t *data, size_t size);
/* Calls give once for a success. kind gets the value of KeyRequest.getRequestType. */
int atltv_drm_key_request(int session, const uint8_t uuid[16], const uint8_t *data, size_t size, const char *mime, int *kind,
                          void (*give)(void *context, const uint8_t *data, size_t size), void *context);
int atltv_drm_update(int session, const uint8_t *data, size_t size);
/* Calls give for each key. status is the key status of Encrypted Media Extensions, where 5 is a released key. */
int atltv_drm_keys(int session, void (*give)(void *context, const uint8_t *id, size_t size, int status), void *context);
/* Calls give for the connected and then for the maximum HDCP level, for example "HDCP-2.2" or "Disconnected". The session can
   be 0. */
int atltv_drm_hdcp(int session, const uint8_t uuid[16], void (*give)(void *context, const uint8_t *text, size_t size), void *context);
bool atltv_drm_device_id(uint8_t out[32]);

atltv_ndk_codec *atltv_ndk_codec_new(const char *name);
void atltv_ndk_codec_delete(atltv_ndk_codec *codec);
void atltv_ndk_codec_configure(atltv_ndk_codec *codec, int width, int height, int fps);
void atltv_ndk_codec_start(atltv_ndk_codec *codec);
void atltv_ndk_codec_stop(atltv_ndk_codec *codec);
/* Gives the index 0, or -1 for a try again. */
long atltv_ndk_codec_dequeue_input(atltv_ndk_codec *codec, int64_t timeout_us);
uint8_t *atltv_ndk_codec_input(atltv_ndk_codec *codec, size_t *size);
/* The video goes to the hardware player, so the output buffer holds no picture. */
uint8_t *atltv_ndk_codec_output(atltv_ndk_codec *codec, size_t *size);
/* The flags of AMediaCodec: 2 codec config, 4 end of stream. */
void atltv_ndk_codec_queue_input(atltv_ndk_codec *codec, size_t offset, size_t size, int64_t pts_us, uint32_t flags);
/* Gives an output index, -1 for a try again or -2 for a format change. */
long atltv_ndk_codec_dequeue_output(atltv_ndk_codec *codec, int64_t *pts_us, bool *eos, int64_t timeout_us);
/* A frame without a time has `time_ns` 0. */
void atltv_ndk_codec_release_output(atltv_ndk_codec *codec, size_t index, bool render, int64_t time_ns);
void atltv_ndk_codec_flush(atltv_ndk_codec *codec);
void atltv_ndk_codec_size(const atltv_ndk_codec *codec, int *width, int *height);

/* Gives NULL when the shared player has no audio stream, and the track then plays its PCM. A new track sets the track speed to 1. */
atltv_player_clock *atltv_player_clock_new(int rate);
void atltv_player_clock_free(atltv_player_clock *clock);
/* Gives false when no shared player is open. */
bool atltv_player_clock_played(atltv_player_clock *clock, int64_t *frames);
/* The first play after the creation or a flush sets the position to 0. */
void atltv_player_clock_start(atltv_player_clock *clock);
void atltv_player_clock_flush(atltv_player_clock *clock);
/* Gives -1 when no shared player is open, else whether the player takes the speed. */
int atltv_player_clock_set_speed(atltv_player_clock *clock, double speed, double pitch);
/* The app wrote PCM that the track drops: it gives the Sonic speed of ExoPlayer and the volume. */
/* An AudioTrack with PCM must wait, because the player of its video has not started. */
bool atltv_player_sound_waits(void);
/* The milliseconds of silence that an AudioTrack with PCM must play next, so that the player can come to its position. */
int atltv_player_take_sound_hold(void);
void atltv_player_clock_written(atltv_player_clock *clock, int64_t bytes, int64_t bytes_per_second, float gain);
void atltv_player_play(bool play);

/* The PCM output for 16-bit samples with 1 or 2 channels. open gives NULL on an error, and the other functions give a
   negative value on an error. write blocks until the output takes the samples and gives the number of written bytes. On
   a paused output it waits until the next play. One thread can pause, flush or unprepare while another writes, and flush
   and unprepare end that write. When the sound server takes no samples for 6 s, these calls fail. close also stops the
   output. */
atltv_audio_out *atltv_audio_out_open(int rate, int channels);
void atltv_audio_out_close(atltv_audio_out *out);
int atltv_audio_out_unprepare(atltv_audio_out *out);
// Prepares or resumes the output, or pauses it. A call in the requested state does nothing.
int atltv_audio_out_play(atltv_audio_out *out, bool play);
bool atltv_audio_out_prepared(atltv_audio_out *out);
int atltv_audio_out_flush(atltv_audio_out *out);
int atltv_audio_out_write(atltv_audio_out *out, const void *pcm, unsigned bytes);
// The rate of the default PulseAudio sink, which the output plays to, or 0 when it is not known.
int atltv_audio_out_sample_rate(void);
/* Writes the id, the Tizen type and the direction of each sound device as 3 ints, for at most max devices.
   Gives the count, or -1 without a sound manager. */
int atltv_audio_devices(int *out, int max);
int atltv_audio_playback_device_type(void);
/* Starts the watch of the sound device connections, which calls audio_devices_changed of struct atltv_backend. */
bool atltv_audio_watch_devices(void);
int atltv_audio_out_frames_per_buffer(void);

/* The PCM input of a microphone for 16-bit samples with 1 or 2 channels. open gives NULL when the TV has no input
   for the rate and the channels, and the other functions give a negative value on an error. record starts or stops
   the input. read blocks until it fills the buffer and gives the number of read bytes. A stop ends a read on
   another thread. buffer_size gives the bytes of one buffer of the input, or -1. */
atltv_audio_in *atltv_audio_in_open(int rate, int channels);
void atltv_audio_in_close(atltv_audio_in *in);
int atltv_audio_in_record(atltv_audio_in *in, bool record);
int atltv_audio_in_read(atltv_audio_in *in, void *pcm, unsigned bytes);
int atltv_audio_in_buffer_size(int rate, int channels);

/* Plays the sound of the TV menus for an effect of AudioManager. Gives false when the TV has no sound for it. */
bool atltv_sound_effect(int effect);

/* The sound pool of the TV for SoundPool. open gives NULL when the TV has no sound pool. A tag names a loaded sound,
   and play gives the ID of a stream. The other functions give 0 or a negative error. */
atltv_sound_pool *atltv_sound_pool_open(void);
void atltv_sound_pool_close(atltv_sound_pool *pool);
int atltv_sound_pool_load(const atltv_sound_pool *pool, const char *path, const char *tag);
int atltv_sound_pool_unload(const atltv_sound_pool *pool, const char *tag);
// Plays passes passes of the sound, or without an end for 0.
int atltv_sound_pool_play(const atltv_sound_pool *pool, const char *tag, unsigned passes, float volume, unsigned *id);
int atltv_sound_pool_pause(const atltv_sound_pool *pool, unsigned id);
int atltv_sound_pool_resume(const atltv_sound_pool *pool, unsigned id);
int atltv_sound_pool_stop(const atltv_sound_pool *pool, unsigned id);
int atltv_sound_pool_set_volume(const atltv_sound_pool *pool, unsigned id, float volume);
// Gives false when the TV stopped or finished the stream.
bool atltv_sound_pool_active(const atltv_sound_pool *pool, unsigned id);

/* DNS-SD of the mDNS daemon for NsdManager. The start functions give NULL without the daemon. One thread calls all
   functions of an operation. next waits at most timeout ms for an event and writes its kind and its fields, each with a
   NUL after it: "found" or "lost" with the name, the type and the domain; "resolved" with the address, the port and
   the TXT record without a NUL; "registered" with the name, the type and the domain; "error" with the code. It gives
   the length, 0 without an event, or -1 when the operation ended. close of a registration ends the service. */
typedef struct atltv_nsd atltv_nsd;
atltv_nsd *atltv_nsd_browse(const char *type);
atltv_nsd *atltv_nsd_resolve(const char *name, const char *type, const char *domain);
atltv_nsd *atltv_nsd_register(const char *name, const char *type, uint16_t port, const void *txt, uint16_t txt_length);
ssize_t atltv_nsd_next(atltv_nsd *operation, uint8_t *out, size_t size, int timeout);
void atltv_nsd_close(atltv_nsd *operation);

/* The panel of the TV. info fills the fields that the TV gives and keeps the others, and gives false without the
   system information of the TV. */
typedef struct {
	int width;
	int height;
	bool hdr;
	bool hdr10_plus;
	int nits;
} atltv_panel;
bool atltv_panel_info(atltv_panel *panel);

/* The language of the TV menus as a BCP 47 tag, for example "de-DE". It writes the tag with a NUL into out, cut to
   size bytes, and gives the length of the tag, 0 when the TV gives none. */
size_t atltv_language_tag(char *out, size_t size);

/* The value of a Tizen system information key as text, for example of "http://tizen.org/system/model_name", or "true"
   or "false" for a feature key. It writes the value with a NUL into out, cut to size bytes, and gives its length, 0
   when the TV does not have the key. */
size_t atltv_system_info(const char *key, char *out, size_t size);

/* The TV settings that atltv_system_setting gives as text. */
enum {
	ATLTV_SETTING_DEVICE_NAME, /* the name that the user gave the TV */
	ATLTV_SETTING_COUNTRY,     /* the ISO 3166 country of the TV locale, for example "DE" */
	ATLTV_SETTING_TIME_24_HOUR, /* "24" or "12" */
	ATLTV_SETTING_PROXY,       /* the HTTP proxy of the network, for example "192.0.2.2:3128" */
	ATLTV_SETTING_CAPTIONS,    /* "1" when the captions of the TV are on, else "0" */
	ATLTV_SETTING_VOICE_GUIDE  /* "1" when the Voice Guide screen reader of the TV is on, else "0" */
};
size_t atltv_system_setting(int which, char *out, size_t size);

/* Starts the watch of the Voice Guide setting, which calls voice_guide_changed of struct atltv_backend. It logs a
   failure and gives false. */
bool atltv_watch_voice_guide(void);
/* Simulates a change of the Voice Guide setting. Only the x86 build of the library has it. */
void atltv_desktop_voice_guide(bool on);

enum {
	ATLTV_NOTIFICATION_DISMISSED = -1, /* the user closed the popup */
	ATLTV_NOTIFICATION_ENDED = -2      /* the time ended or the TV closed the popup */
};
/* Shows a popup of the TV over the app, with at most 6 buttons. The number names the popup in atltv_notification_hide
   and in notification_event of struct atltv_backend. It logs a failure and gives false. Main thread only. */
bool atltv_notification_show(int number, const char *title, const char *text, const char *const *buttons, int count);
/* Removes a popup without an event. Main thread only. */
void atltv_notification_hide(int number);
/* Simulates the event of the newest popup. Only the x86 build of the library has it. */
void atltv_desktop_notification(int event);

/* The apps of the TV that the user can start, without this app, one line each: the application ID, the label, the icon
   file or nothing, 1 for an app of the firmware or 0, the APK of an Android app or nothing, and the time of its last
   change, with a tab between them. A launcher also gets "Samsung Home", and an entry with its own name and the ID
   io.github.tizenforge.atl.home while it is not the Home app. A start of that entry makes it the Home app. It writes the text like atltv_system_info. */
size_t atltv_installed_apps(bool launcher, char *out, size_t size);

/* Writes the signer certificate of the Tizen package of the app with the ID, as Base64 of the DER bytes, like
   atltv_system_info. The text is empty when the package has no signature. */
size_t atltv_app_signer(const char *id, char *out, size_t size);
/* Starts a watch of the installed apps, which calls apps_changed of struct atltv_backend. It logs a failure and gives
   false. */
bool atltv_watch_apps(void);
/* Starts an app of the TV. The entry of this app makes it the Home app. It shows a failure with message_shown and gives false. */
bool atltv_launch_app(const char *id);
/* Opens the page of the System package that has the Home app. Gives false when the TV does not have this page. */
bool atltv_open_home_page(void);
/* Makes this app or Samsung Home the Home app. It shows a failure with message_shown and gives false. */
bool atltv_select_home(bool own);
/* Starts an activity in another ATL app. The intent is a text of Intent.toUri. It logs a failure and gives false. */
bool atltv_start_activity(const char *id, const char *intent);
/* Makes the app manager of the TV start this app again when the process ends, as a restart. The intent is a text of
   Intent.toUri for the first activity, or NULL. It logs a failure and gives false. */
bool atltv_restart(const char *intent);
/* The TV shows this app for the Home key. */
bool atltv_is_home(void);
/* The Home app of the TV: the application ID, the label, and 1 while a change of the Home app is open or 0, with a tab
   between them. It writes the text like atltv_system_info. */
size_t atltv_home_app(char *out, size_t size);
/* Runs one job of the app installer of the TV and waits for its end, which can take minutes because the TV asks the user.
   The job "install" has the paths of the base APK and its splits in the data folder of the app, their SHA-256 hashes in
   lower-case hexadecimal, and the path of a PNG icon in the same folder or an empty text. A line feed is between two paths
   or two hashes. The jobs "remove", "disable" and "enable" have the application ID of
   atltv_installed_apps and two empty texts. It calls progress on the same thread with the phase and its percentage. It writes the
   error code, a tab and an English reason like atltv_system_info, or an empty text for a success. */
size_t atltv_install(const char *job, const char *target, const char *sha256, const char *icon,
                     void (*progress)(void *data, const char *phase, int percent), void *data, char *out, size_t size);
/* Cancels the job that atltv_install runs on another thread. The TV ignores it after the start of the installation. */
void atltv_install_cancel(void);
/* The inputs of the TV, one line each: the HDMI port or 0 for the tuner, 1 for an input with a device or 0, the name that
   the TV shows and the icon file or nothing, with a tab between them. It writes the text like atltv_system_info. */
size_t atltv_tv_inputs(char *out, size_t size);
/* Starts a watch of the inputs, which calls inputs_changed of struct atltv_backend. It logs a failure and gives false. */
bool atltv_watch_inputs(void);
/* Shows an HDMI port, or the tuner for 0, on the screen. The app goes to the background. It logs a failure and gives
   false. */
bool atltv_select_input(int port);
/* Brings the window of this app in front of the other apps. It logs a failure and gives false. */
bool atltv_raise(void);
enum {
	ATLTV_POWER_OFF = 0,       /* as the power key of the remote */
	ATLTV_POWER_RESTART = 1,
	ATLTV_POWER_SCREEN_OFF = 2 /* the sound continues, and a key turns the panel on */
};
/* Does one of these actions. It logs a failure and gives false. */
bool atltv_power(int action);
/* Restarts the timer of the TV screen saver, as a key of the remote does. */
void atltv_user_activity(void);
/* Starts a watch of the panel, which calls display_changed of struct atltv_backend. It logs a failure and gives false. */
bool atltv_watch_display(void);
/* Simulates a change of the panel. Only the x86 build of the library has it. */
void atltv_desktop_display(bool on);
enum {
	ATLTV_MEMORY_NORMAL = 0,
	ATLTV_MEMORY_SOFT_WARNING = 1,
	ATLTV_MEMORY_HARD_WARNING = 2 /* the TV starts to end apps */
};
/* Simulates an ATLTV_MEMORY_ state. Only the x86 build of the library has it. */
void atltv_desktop_low_memory(int warning);
/* Simulate a change of the installed apps, and the Home key with this app as the Home app. Only the x86 build of the
   library has them. */
void atltv_desktop_apps(void);
void atltv_desktop_home(void);
/* Connects or disconnects the device at HDMI 2. Only the x86 build of the library has it. */
void atltv_desktop_inputs(void);

/* The newest OpenGL ES version of the driver in the 0xMMMMmmmm form of ConfigurationInfo, or 0 when it is unknown. */
int atltv_gles_version(void);

/* The removable storages of the TV, for example USB drives, one line each: the mount folder, a tab and the
   Environment.MEDIA_ state ("mounted", "mounted_ro", "removed", "unmountable" or "unknown"). It writes the text like
   atltv_system_info. */
size_t atltv_storage_volumes(char *out, size_t size);
/* Starts a watch of the removable storages, which calls storages_changed of struct atltv_backend. It logs a failure
   and gives false. */
bool atltv_watch_storages(void);

/* Sends a view request for the URI to the TV, which opens it in the app for it, for example the browser. Gives 0 when
   the TV accepted the request. */
int atltv_open_uri(const char *uri);

/* A codec of a video decoder of the TV with its largest size and the frame rate at that size. */
typedef struct {
	char name[32];
	int width;
	int height;
	int fps;
} atltv_video_decoder;
/* Writes up to capacity codecs into out and gives the number of codecs of the TV. A TV that does not list its
   decoders gives careful limits without AV1. */
size_t atltv_video_decoders(atltv_video_decoder *out, size_t capacity);
bool atltv_av1_decoder(void);

/* The metadata extractor of the TV for MediaMetadataRetriever. open gives NULL when the file has no audio and no video
   stream. open_fd maps up to 128 MiB of a descriptor without a path. */
atltv_metadata *atltv_metadata_open_path(const char *path, atltv_metadata_info *info);
atltv_metadata *atltv_metadata_open_fd(int fd, int64_t offset, int64_t length, atltv_metadata_info *info);
/* Gives false after an open found no extractor library. */
bool atltv_metadata_available(void);
void atltv_metadata_close(atltv_metadata *metadata);
/* An RGB888 frame in the size of the video. A negative time gives the thumbnail frame. */
atltv_metadata_data *atltv_metadata_frame(const atltv_metadata *metadata, int64_t time_us, bool accurate, const uint8_t **rgb, size_t *size);
atltv_metadata_data *atltv_metadata_artwork(const atltv_metadata *metadata, const uint8_t **bytes, size_t *size);
void atltv_metadata_data_free(atltv_metadata_data *data);

/* The WebView on the Chromium engine of the TV (EWK). A WebView keeps the JNI weak reference of create and gives it back
   to web_release of struct atltv_backend. The engine calls the functions of the backend below on its own threads. */
typedef struct atltv_web atltv_web;
typedef struct atltv_web_bridge_call atltv_web_bridge_call;
typedef struct atltv_web_intercept atltv_web_intercept;
typedef struct atltv_web_question atltv_web_question;
/* Starts the engine thread at the first call. arguments is a comma list of Chromium switches. */
bool atltv_web_start(const char *arguments, float density, const char *hidden, const char *proxy);
bool atltv_web_used(void);
/* The Chromium version that the apps get. The text stays valid. */
const char *atltv_web_engine_version(void);
atltv_web *atltv_web_create(void *java);
void atltv_web_forget(atltv_web *web);
void atltv_web_prewarm(void);
/* headers has a name and a value for each of the count / 2 headers. */
void atltv_web_load_url(atltv_web *web, const char *url, const char *method, const char *const *headers, size_t count, const uint8_t *body, size_t size);
/* overview is the wide viewport and the overview mode of the Android WebView together. */
void atltv_web_set_settings(atltv_web *web, const char *user_agent, bool javascript, bool overview);
void atltv_web_go(atltv_web *web, int steps);
void atltv_web_reload(atltv_web *web);
void atltv_web_stop(atltv_web *web);
void atltv_web_find(atltv_web *web, const char *text, bool forward);
/* The cookies belong to all WebViews. policy: 0 keeps all cookies, 1 keeps none, 2 keeps those of the site of the page. */
void atltv_web_set_cookie_policy(int policy);
void atltv_web_clear_cookies(void);
void atltv_web_clear_cache(void);
void atltv_web_clear_form_data(void);
void atltv_web_clear_history(atltv_web *web);
// Stops or continues the scripts and the timers of all views.
void atltv_web_pause_timers(bool paused);
void atltv_web_load_data(atltv_web *web, const char *base, const uint8_t *data, size_t size, const char *mime);
void atltv_web_set_bridge_script(atltv_web *web, const char *script);
/* Blocks until the page calls the bridge. A call without a message is the start of a new document. reply frees the call. */
atltv_web_bridge_call *atltv_web_next_bridge_call(void);
void *atltv_web_bridge_view(const atltv_web_bridge_call *call);
const char *atltv_web_bridge_message(const atltv_web_bridge_call *call);
void atltv_web_bridge_reply(atltv_web_bridge_call *call, const char *reply);
/* callback is a JNI global reference, which web_result of struct atltv_backend gets. */
void atltv_web_evaluate(atltv_web *web, const char *script, void *callback);
void atltv_web_set_frames(atltv_web *web, bool on);
/* Gives the size of the last frame, the width in the high 32 bits. */
int64_t atltv_web_frame_size(atltv_web *web, int width, int height);
/* Calls copy with premultiplied BGRA rows without padding while the frame is locked. */
void atltv_web_copy_frame(atltv_web *web, void (*copy)(void *target, const uint8_t *pixels, int width, int height), void *target);
bool atltv_web_send_key(atltv_web *web, int code, bool down, int unicode);
void atltv_web_set_override(atltv_web *web, bool on);
void atltv_web_set_intercept(atltv_web *web, bool on);
/* Blocks until a page sends a request. answer frees the request, and status 0 sends it to the network. headers has count
   strings, names and values in turn. */
atltv_web_intercept *atltv_web_next_intercept(void);
void *atltv_web_intercept_view(const atltv_web_intercept *it);
const char *atltv_web_intercept_url(const atltv_web_intercept *it);
const char *atltv_web_intercept_method(const atltv_web_intercept *it);
void atltv_web_intercept_answer(atltv_web_intercept *it, int status, const char *reason, const char *type, const char *const *headers, size_t count, const uint8_t *body, size_t size);
/* The main thread calls started before shouldOverrideUrlLoading, and answer after it. answer frees the question. */
void atltv_web_question_started(const atltv_web_question *question);
void atltv_web_question_answer(const atltv_web_question *question, bool ignore);

/* TextToSpeech on the TTS engine of the TV. create gives NULL without an engine, and its events go to speech_event of
   struct atltv_backend with java, a JNI weak reference. destroy gives java back, and the backend frees it after the
   events that are on their way. A voice is a line of a language such as "en_US", a space and the Tizen voice type
   (0 auto, 1 male, 2 female, 3 child). speak gives the number of the utterance in the events, or -1. language NULL
   takes the voice of the TV setting, and speed 0 the default speed (1 to 15). */
enum { ATLTV_TTS_READY, ATLTV_TTS_START, ATLTV_TTS_DONE, ATLTV_TTS_ERROR };
typedef struct atltv_tts atltv_tts;
atltv_tts *atltv_tts_create(void *java);
void *atltv_tts_destroy(atltv_tts *tts);
int atltv_tts_speak(const atltv_tts *tts, const char *text, const char *language, int voice, int speed);
bool atltv_tts_stop(const atltv_tts *tts);
/* The voices of the engine, one line each, or NULL before ATLTV_TTS_READY. Free the text with atltv_speech_text_free. */
char *atltv_tts_voices(const atltv_tts *tts);
char *atltv_tts_default_voice(const atltv_tts *tts);
void atltv_speech_text_free(char *text);

/* SpeechRecognizer on the STT engine of the TV, in the same way as TextToSpeech. The engine sends the audio to the
   servers of Samsung. start works after ATLTV_STT_READY, takes language NULL for the default language, and gives 0 or
   a SpeechRecognizer error. stop with cancel ends without a result. */
enum { ATLTV_STT_READY = 10, ATLTV_STT_RECORDING, ATLTV_STT_PROCESSING, ATLTV_STT_RESULT, ATLTV_STT_PARTIAL, ATLTV_STT_ERROR };
typedef struct atltv_stt atltv_stt;
/* Gives true when the TV has an STT engine. The first call connects a client to find out. */
bool atltv_stt_available(void);
atltv_stt *atltv_stt_create(void *java);
void *atltv_stt_destroy(atltv_stt *stt);
int atltv_stt_start(const atltv_stt *stt, const char *language, bool partial);
bool atltv_stt_stop(const atltv_stt *stt, bool cancel);

/* The functions of the backend that the host calls. The host is loaded before the backend, so the backend gives
   them with atltv_set_backend when it is loaded. The host keeps the pointer. */
struct atltv_backend {
	void (*media_log)(const char *line);
	const char *(*media_data_dir)(void);
	void (*media_surface)(uint32_t *surface, int *width, int *height);
	void (*media_composite)(void);
	void (*media_started)(void);
	bool (*media_muted)(void);
	/* Sends the dlog messages of the player libraries to the log of the backend. */
	void (*media_hook_player_log)(void);
	/* The WebView functions run on any thread and call Java on the main thread. web_should_override calls
	   atltv_web_question_started and atltv_web_question_answer there. */
	void (*web_load_changed)(void *java, int state, const char *url);
	void (*web_invalidate)(void *java);
	void (*web_unhandled_key)(void *java, int code);
	void (*web_port_message)(void *java, const char *message);
	void (*web_received_error)(void *java, int code, const char *description, const char *url, bool started);
	void (*web_should_override)(void *java, const char *url, const char *method, bool redirect, const atltv_web_question *question);
	void (*web_result)(void *callback, const char *value);
	void (*web_release)(void *java);
	void (*web_progress)(void *java, int percent);
	/* items has the URL, the original URL and the title of each of the count / 3 pages. */
	void (*web_history)(void *java, const char *const *items, size_t count, int current, bool reload);
	void (*web_text_found)(void *java, int count);
	void (*web_download)(void *java, const char *url);
	/* An event of a TextToSpeech or a SpeechRecognizer, which calls internalEvent of the Java object on the main
	   thread. kind is an ATLTV_TTS_ or ATLTV_STT_ value. number is the utterance of a TTS event. code is the Tizen
	   error of ATLTV_TTS_ERROR and the SpeechRecognizer error of ATLTV_STT_ERROR. text has the candidates of a result,
	   one line each. */
	void (*speech_event)(void *java, int kind, int number, int code, const char *text);
	/* A sound device was connected or removed. It calls AudioManager.onDevicesChanged on the main thread. */
	void (*audio_devices_changed)(void);
	/* The Voice Guide setting changed. It calls AtlAccessibilityManagerService.onVoiceGuideChanged on the main thread. */
	void (*voice_guide_changed)(void);
	/* A popup of atltv_notification_show ended. event is the index of the pressed button or an ATLTV_NOTIFICATION_ value.
	   It calls AtlNotificationPopups.onEvent on the main thread. */
	void (*notification_event)(int number, int event);
	/* The installed apps changed. It calls AtlTizenApps.onAppsChanged on the main thread. */
	void (*apps_changed)(void);
	/* The user pressed the Home key while this app is the Home app. It calls Activity.onHomeRequested on the main
	   thread. */
	void (*home_requested)(void);
	/* Shows a text to the user. It calls AtlTizenApps.onMessage on the main thread. */
	void (*message_shown)(const char *text);
	/* The list of atltv_tv_inputs can be different. It calls AtlTvInputManagerService.onInputsChanged on the main
	   thread. */
	void (*inputs_changed)(void);
	/* The panel of the TV went on or off. It calls AtlPower.onDisplayChanged on the main thread. */
	void (*display_changed)(bool on);
	/* An ATLTV_DRM_ event of a session. It calls MediaDrm.postEventFromNative on a thread of the host. */
	void (*drm_event)(int session, int event);
	/* Another ATL app sent an intent, as a text of Intent.toUri. It calls Activity.onIntentReceived on the main thread. */
	void (*intent_received)(const char *text);
	/* The TV changed its ATLTV_MEMORY_ state. It calls ActivityThread.onLowMemoryWarning on the main thread. */
	void (*low_memory)(int warning);
	/* A removable storage, for example a USB drive, came or went. It calls AtlStorages.onStoragesChanged on the main
	   thread. */
	void (*storages_changed)(void);
};

void atltv_set_backend(const struct atltv_backend *calls);

#ifdef __cplusplus
}
#endif

#endif
