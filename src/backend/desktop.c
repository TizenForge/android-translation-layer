#define _GNU_SOURCE
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <ctype.h>
#include <fcntl.h>
#include <jni.h>
#include <linux/input.h>
#include <linux/uinput.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/eventfd.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>

#include "host.h"

struct action {
	long ms;
	char kind[8];
	float a, b;
	char text[64];
};

/* A command of the Android uinput tool, at its time from the "uinput" action. */
struct uinput_command {
	long ms;
	int kind;
	int device;
	int type, code, value;
	struct atltv_input_device *description;
};

struct desktop {
	struct atltv_host host;
	struct uinput_command *uinput;
	int uinput_count, next_uinput;
	long start_ms, seconds;
	struct action actions[1024];
	int action_count, next_action;
	int live_actions;
	char live[512];
	size_t live_length;
	const char *dump_dir;
	long dump_every_ms, next_dump_ms;
	int dumps;
	EGLDisplay display;
	EGLContext context;
};

static long now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

static long elapsed(struct desktop *desktop) { return now_ms() - desktop->start_ms; }

static void dump(struct desktop *desktop)
{
	int w = desktop->host.width, h = desktop->host.height;
	unsigned char *pixels = malloc((size_t)w * h * 4);
	glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
	char path[512];
	snprintf(path, sizeof(path), "%s/frame-%03d.ppm", desktop->dump_dir, desktop->dumps++);
	FILE *f = fopen(path, "wb");
	if (f) {
		fprintf(f, "P6\n%d %d\n255\n", w, h);
		for (int y = h - 1; y >= 0; y--)
			for (int x = 0; x < w; x++)
				fwrite(pixels + ((size_t)y * w + x) * 4, 1, 3, f);
		fclose(f);
		fprintf(stderr, "desktop: %ld ms dump %s\n", elapsed(desktop), path);
	}
	free(pixels);
}

enum { uinput_register, uinput_inject, uinput_close };

/* A JSON value of a uinput file, read as android.util.JsonReader reads it in lenient mode. */
struct json {
	char kind;
	char *text;
	struct json *items;
	char **names;
	int count;
};

static void json_space(const char **p)
{
	while (isspace((unsigned char)**p) || **p == ',' || **p == ':' || **p == ';' || **p == '=')
		(*p)++;
}

static int json_parse(const char **p, struct json *out)
{
	json_space(p);
	memset(out, 0, sizeof(*out));
	if (**p == '{' || **p == '[') {
		char close = **p == '{' ? '}' : ']';
		out->kind = **p;
		(*p)++;
		for (;;) {
			json_space(p);
			if (!**p)
				return 0;
			if (**p == close) {
				(*p)++;
				return 1;
			}
			out->items = realloc(out->items, (out->count + 1) * sizeof(struct json));
			out->names = realloc(out->names, (out->count + 1) * sizeof(char *));
			out->names[out->count] = NULL;
			if (close == '}') {
				struct json name;
				if (!json_parse(p, &name) || name.kind != 's')
					return 0;
				out->names[out->count] = name.text;
			}
			if (!json_parse(p, &out->items[out->count]))
				return 0;
			out->count++;
		}
	}
	out->kind = 's';
	const char *start = *p;
	if (**p == '"') {
		start = ++(*p);
		while (**p && **p != '"')
			(*p)++;
		out->text = strndup(start, *p - start);
		if (**p)
			(*p)++;
		return 1;
	}
	while (**p && !isspace((unsigned char)**p) && !strchr(",:]}", **p))
		(*p)++;
	out->text = strndup(start, *p - start);
	return *p > start;
}

static const struct json *json_get(const struct json *object, const char *name)
{
	for (int i = 0; i < object->count; i++)
		if (object->names[i] && !strcmp(object->names[i], name))
			return &object->items[i];
	return NULL;
}

static int json_int(const struct json *value) { return value && value->text ? (int)strtol(value->text, NULL, 0) : 0; }

static void set_bit(unsigned char *bits, size_t size, int bit)
{
	if (bit >= 0 && (size_t)bit < size * 8)
		bits[bit / 8] |= 1 << (bit % 8);
}

static void add_uinput(struct desktop *desktop, struct uinput_command command)
{
	desktop->uinput = realloc(desktop->uinput, (desktop->uinput_count + 1) * sizeof(*desktop->uinput));
	desktop->uinput[desktop->uinput_count++] = command;
}

/* The commands of the uinput tool (frameworks/base/cmds/uinput): a device takes its delays one after the other,
   and it closes 1 ms after the last of them. */
static void load_uinput(struct desktop *desktop, const char *path, long start_ms)
{
	FILE *f = fopen(path, "r");
	if (!f) {
		fprintf(stderr, "desktop: cannot open %s\n", path);
		return;
	}
	char *text = NULL;
	size_t size = 0;
	FILE *mem = open_memstream(&text, &size);
	char chunk[4096];
	size_t n;
	while ((n = fread(chunk, 1, sizeof(chunk), f)) > 0)
		fwrite(chunk, 1, n, mem);
	fclose(mem);
	fclose(f);
	long device_ms[16];
	int devices[16], device_count = 0;
	const char *p = text;
	struct json event;
	while (json_parse(&p, &event)) {
		if (event.kind != '{')
			continue;
		int id = json_int(json_get(&event, "id"));
		const struct json *command = json_get(&event, "command");
		int slot = -1;
		for (int i = 0; i < device_count; i++)
			if (devices[i] == id)
				slot = i;
		if (command && !strcmp(command->text, "register") && slot < 0 && device_count < 16) {
			slot = device_count++;
			devices[slot] = id;
			device_ms[slot] = start_ms;
			struct atltv_input_device *d = calloc(1, sizeof(*d));
			d->id = 100 + id;
			const struct json *name = json_get(&event, "name");
			d->name = strdup(name && name->text ? name->text : "");
			d->location = "";
			d->unique_id = "";
			const struct json *bus = json_get(&event, "bus");
			d->bus = bus && bus->text && !strcasecmp(bus->text, "bluetooth") ? BUS_BLUETOOTH : BUS_USB;
			d->vendor = json_int(json_get(&event, "vid"));
			d->product = json_int(json_get(&event, "pid"));
			d->version = 1;
			const struct json *configuration = json_get(&event, "configuration");
			for (int i = 0; configuration && i < configuration->count; i++) {
				const struct json *data = json_get(&configuration->items[i], "data");
				int type = json_int(json_get(&configuration->items[i], "type"));
				for (int j = 0; data && j < data->count; j++) {
					int bit = json_int(&data->items[j]);
					if (type == (UI_SET_KEYBIT & 0xff))
						set_bit(d->key_bits, sizeof(d->key_bits), bit);
					else if (type == (UI_SET_ABSBIT & 0xff))
						set_bit(d->abs_bits, sizeof(d->abs_bits), bit);
					else if (type == (UI_SET_RELBIT & 0xff))
						set_bit(d->rel_bits, sizeof(d->rel_bits), bit);
					else if (type == (UI_SET_MSCBIT & 0xff))
						set_bit(d->msc_bits, sizeof(d->msc_bits), bit);
					else if (type == (UI_SET_LEDBIT & 0xff))
						set_bit(d->led_bits, sizeof(d->led_bits), bit);
					else if (type == (UI_SET_SWBIT & 0xff))
						set_bit(d->sw_bits, sizeof(d->sw_bits), bit);
					else if (type == (UI_SET_FFBIT & 0xff))
						set_bit(d->ff_bits, sizeof(d->ff_bits), bit);
					else if (type == (UI_SET_PROPBIT & 0xff))
						set_bit(d->prop_bits, sizeof(d->prop_bits), bit);
				}
			}
			const struct json *abs = json_get(&event, "abs_info");
			for (int i = 0; abs && i < abs->count; i++) {
				int code = json_int(json_get(&abs->items[i], "code"));
				const struct json *info = json_get(&abs->items[i], "info");
				if (code < 0 || code >= 64 || !info)
					continue;
				d->abs[code] = (struct atltv_abs_info){json_int(json_get(info, "value")), json_int(json_get(info, "minimum")), json_int(json_get(info, "maximum")),
				                                       json_int(json_get(info, "fuzz")), json_int(json_get(info, "flat")), json_int(json_get(info, "resolution"))};
			}
			add_uinput(desktop, (struct uinput_command){start_ms, uinput_register, 100 + id, 0, 0, 0, d});
		} else if (slot >= 0 && command && !strcmp(command->text, "delay")) {
			device_ms[slot] += json_int(json_get(&event, "duration"));
		} else if (slot >= 0 && command && !strcmp(command->text, "inject")) {
			const struct json *events = json_get(&event, "events");
			for (int i = 0; events && i + 2 < events->count; i += 3)
				add_uinput(desktop, (struct uinput_command){device_ms[slot], uinput_inject, 100 + id, json_int(&events->items[i]), json_int(&events->items[i + 1]), json_int(&events->items[i + 2]), NULL});
		}
	}
	for (int i = 0; i < device_count; i++)
		add_uinput(desktop, (struct uinput_command){device_ms[i] + 1, uinput_close, 100 + devices[i], 0, 0, 0, NULL});
	free(text);
	fprintf(stderr, "desktop: %ld ms uinput %s with %d commands\n", start_ms, path, desktop->uinput_count);
}

static void run_uinput(struct desktop *desktop)
{
	struct atltv_input *in = &desktop->host.input;
	while (desktop->next_uinput < desktop->uinput_count) {
		int due = -1;
		for (int i = desktop->next_uinput; i < desktop->uinput_count; i++)
			if (desktop->uinput[i].ms <= elapsed(desktop) && (due < 0 || desktop->uinput[i].ms < desktop->uinput[due].ms))
				due = i;
		if (due < 0)
			return;
		struct uinput_command c = desktop->uinput[due];
		memmove(&desktop->uinput[desktop->next_uinput + 1], &desktop->uinput[desktop->next_uinput], (due - desktop->next_uinput) * sizeof(c));
		desktop->next_uinput++;
		if (c.kind == uinput_register) {
			fprintf(stderr, "desktop: %ld ms uinput register %s\n", elapsed(desktop), c.description->name);
			in->device_added(in->user, c.description);
		} else if (c.kind == uinput_inject) {
			in->device_event(in->user, c.device, 0, c.type, c.code, c.value);
		} else {
			fprintf(stderr, "desktop: %ld ms uinput close\n", elapsed(desktop));
			in->device_removed(in->user, c.device);
		}
	}
}

static const int power_button_keys[] = {KEY_POWER};

static const int qwerty2_keys[] = {
	0x1, 0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8, 0x9, 0xa, 0xb, 0xc, 0xd, 0xe, 0xf, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16,
	0x17, 0x18, 0x19, 0x1a, 0x1b, 0x1c, 0x1d, 0x1e, 0x1f, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x29,
	0x2a, 0x2b, 0x2c, 0x2d, 0x2e, 0x2f, 0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38, 0x39, 0x3a, 0x3b, 0x3c,
	0x3d, 0x3e, 0x3f, 0x40, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4a, 0x4b, 0x4c, 0x4d, 0x4e, 0x4f,
	0x50, 0x51, 0x52, 0x53, 0x56, 0x57, 0x58, 0x59, 0x5b, 0x5c, 0x60, 0x61, 0x62, 0x63, 0x64, 0x65, 0x66, 0x67, 0x68,
	0x69, 0x6a, 0x6b, 0x6c, 0x6d, 0x6e, 0x6f, 0x71, 0x72, 0x73, 0x74, 0x75, 0x77, 0x78, 0x79, 0x7c, 0x7d, 0x7e, 0x7f,
	0x80, 0x81, 0x82, 0x83, 0x84, 0x85, 0x86, 0x87, 0x88, 0x89, 0x8a, 0x8b, 0x8c, 0x8e, 0x8f, 0x98, 0x9b, 0x9c, 0x9d,
	0x9e, 0x9f, 0xa3, 0xa4, 0xa5, 0xa6, 0xac, 0xad, 0xd9, 0xe0, 0xe1, 0xe2, 0xe5, 0xe6, 0xe7, 0xe8, 0xf8, 0x174, 0x18f,
	0x1c4, 0x1c5, 0x244, 0x245, 0x246, 0x247, 0x248, 0x249, 0x24a
};

static const int keyboard_keys[] = {
	0x1, 0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8, 0x9, 0xa, 0xb, 0xc, 0xd, 0xe, 0xf, 0x10, 0x11, 0x12, 0x13, 0x14, 0x15, 0x16,
	0x17, 0x18, 0x19, 0x1a, 0x1b, 0x1c, 0x1d, 0x1e, 0x1f, 0x20, 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x29,
	0x2a, 0x2b, 0x2c, 0x2d, 0x2e, 0x2f, 0x30, 0x31, 0x32, 0x33, 0x34, 0x35, 0x36, 0x37, 0x38, 0x39, 0x3a, 0x3b, 0x3c,
	0x3d, 0x3e, 0x3f, 0x40, 0x41, 0x42, 0x43, 0x44, 0x45, 0x46, 0x47, 0x48, 0x49, 0x4a, 0x4b, 0x4c, 0x4d, 0x4e, 0x4f,
	0x50, 0x51, 0x52, 0x53, 0x55, 0x56, 0x57, 0x58, 0x59, 0x5a, 0x5b, 0x5c, 0x5d, 0x5e, 0x5f, 0x60, 0x61, 0x62, 0x63,
	0x64, 0x66, 0x67, 0x68, 0x69, 0x6a, 0x6b, 0x6c, 0x6d, 0x6e, 0x6f, 0x70, 0x71, 0x72, 0x73, 0x74, 0x75, 0x76, 0x77,
	0x79, 0x7a, 0x7b, 0x7c, 0x7d, 0x7e, 0x7f, 0x80, 0x8c, 0x8e, 0x8f, 0x9b, 0x9c, 0x9d, 0x9e, 0x9f, 0xa3, 0xa4, 0xa5,
	0xa6, 0xac, 0xad, 0xb7, 0xb8, 0xb9, 0xd9, 0xe2
};

static const int virtual_search_keys[] = {
	0x2, 0x3, 0x4, 0x5, 0x6, 0x7, 0x8, 0x9, 0xa, 0xb, 0xe, 0x1c, 0x3b, 0x3c, 0x3d, 0x3e, 0x3f, 0x40, 0x41, 0x42, 0x43,
	0x44, 0x57, 0x58, 0x67, 0x69, 0x6a, 0x6c, 0x71, 0x72, 0x73, 0x74, 0x8b, 0x96, 0x9e, 0xa3, 0xa4, 0xa5, 0xa6, 0xa7,
	0xa8, 0xac, 0xc9, 0xcf, 0xd0, 0xd9, 0x130, 0x131, 0x133, 0x134, 0x161, 0x165, 0x166, 0x16c, 0x16d, 0x16e, 0x172,
	0x179, 0x184, 0x188, 0x18e, 0x18f, 0x190, 0x191, 0x192, 0x193, 0x1d2, 0x1d3, 0x1d4, 0x1d5, 0x1d6, 0x1d7, 0x1d8, 0x1d9,
	0x1da, 0x1db, 0x1dc, 0x1dd, 0x247
};

static void add_device(struct desktop *desktop, int id, const char *name, const char *location, int bus, int vendor, int product, int version, const int *keys, size_t key_count, int leds)
{
	struct atltv_input_device *d = calloc(1, sizeof(*d));
	d->id = id;
	d->name = name;
	d->location = location;
	d->unique_id = "";
	d->bus = bus;
	d->vendor = vendor;
	d->product = product;
	d->version = version;
	for (size_t i = 0; i < key_count; i++)
		set_bit(d->key_bits, sizeof(d->key_bits), keys[i]);
	for (int led = LED_NUML; leds && led <= LED_SCROLLL; led++)
		set_bit(d->led_bits, sizeof(d->led_bits), led);
	desktop->host.input.device_added(desktop->host.input.user, d);
}

#define KEYS(list) list, sizeof(list) / sizeof(list[0])

/* The key devices of the Android emulator, in the order of its event nodes, with the identifiers of "dumpsys input" and the bits of "getevent -p".
   The AOSP files qwerty2.idc, qwerty.kl and qwerty2.kcm describe qwerty2. The emulator also has a mouse, which the port has no mapper for. */
static void input_devices(void *ctx)
{
	struct desktop *desktop = ctx;
	add_device(desktop, 1, "Power Button", "LNXPWRBN/button/input0", BUS_HOST, 0x0000, 0x0001, 0x0000, KEYS(power_button_keys), 0);
	add_device(desktop, 2, "qwerty2", "virtio10/input0", BUS_VIRTUAL, 0x0627, 0x0001, 0x0001, KEYS(qwerty2_keys), 1);
	add_device(desktop, 4, "AT Translated Set 2 keyboard", "isa0060/serio0/input0", BUS_I8042, 0x0001, 0x0001, 0xab41, KEYS(keyboard_keys), 1);
	add_device(desktop, 5, "virtual-search", "", BUS_VIRTUAL, 0x18d1, 0x0100, 0x0001, KEYS(virtual_search_keys), 0);
}

static void prepare(void *ctx) { (void)ctx; }

/* KEYBOARD=1: a host keyboard that only logs, for the t* actions. */
static void keyboard_show(void *ctx, int purpose, int hints) { fprintf(stderr, "desktop: keyboard show %d %#x\n", purpose, hints); }
static void keyboard_hide(void *ctx) { fprintf(stderr, "desktop: keyboard hide\n"); }
static void keyboard_cursor(void *ctx, int x, int y, int width, int height) { fprintf(stderr, "desktop: keyboard cursor %d %d %d %d\n", x, y, width, height); }
static void keyboard_reset(void *ctx) { fprintf(stderr, "desktop: keyboard reset\n"); }
static void keyboard_return_key(void *ctx, int type) { fprintf(stderr, "desktop: keyboard return key %d\n", type); }
static void keyboard_surrounding(void *ctx, const char *text, int cursor) { fprintf(stderr, "desktop: keyboard surrounding %zu bytes, cursor %d\n", strlen(text), cursor); }
static void keep_screen_on(int on) { fprintf(stderr, "desktop: keep screen on %d\n", on); }

static void run_action(struct desktop *desktop, struct action *a)
{
	const char *kind = a->kind;
	if (*kind == 'h')
		kind++;
	else
		fprintf(stderr, "desktop: %ld ms %s %g %g\n", elapsed(desktop), a->kind, a->a, a->b);
	struct atltv_input *in = &desktop->host.input;
	if (!strcmp(kind, "key")) {
		in->key(in->user, (int)a->a, 1);
		in->key(in->user, (int)a->a, 0);
	} else if (!strcmp(kind, "kdown")) {
		in->key(in->user, (int)a->a, 1);
	} else if (!strcmp(kind, "kup")) {
		in->key(in->user, (int)a->a, 0);
	} else if (!strcmp(a->kind, "down")) {
		in->touch(in->user, 0, (int)a->a, (int)a->b);
	} else if (!strcmp(a->kind, "up")) {
		in->touch(in->user, 1, (int)a->a, (int)a->b);
	} else if (!strcmp(a->kind, "tap")) {
		in->touch(in->user, 0, (int)a->a, (int)a->b);
		in->touch(in->user, 1, (int)a->a, (int)a->b);
	} else if (!strcmp(a->kind, "dump")) {
		dump(desktop);
	} else if (!strcmp(a->kind, "views")) {
		atltv_log_views();
	} else if (!strcmp(a->kind, "visible") && desktop->host.visibility) {
		desktop->host.visibility(a->a != 0);
	} else if (!strcmp(a->kind, "tcommit")) {
		atltv_keyboard_event(ATLTV_KEYBOARD_COMMIT, a->text, 0, 0);
	} else if (!strcmp(a->kind, "tpre")) {
		atltv_keyboard_event(ATLTV_KEYBOARD_PREEDIT, a->text, (int)a->a, 0);
	} else if (!strcmp(a->kind, "tdel")) {
		atltv_keyboard_event(ATLTV_KEYBOARD_DELETE, NULL, (int)a->a, (int)a->b);
	} else if (!strcmp(a->kind, "tkey")) {
		atltv_keyboard_event(ATLTV_KEYBOARD_KEY, NULL, (int)a->a, 1);
		atltv_keyboard_event(ATLTV_KEYBOARD_KEY, NULL, (int)a->a, 0);
	} else if (!strcmp(a->kind, "tpanel")) {
		atltv_keyboard_event(ATLTV_KEYBOARD_PANEL, NULL, (int)a->a, (int)a->b);
	} else if (!strcmp(a->kind, "voice")) {
		atltv_desktop_voice_guide(a->a != 0);
	} else if (!strcmp(a->kind, "notice")) {
		atltv_desktop_notification((int)a->a);
	} else if (!strcmp(a->kind, "apps")) {
		atltv_desktop_apps();
	} else if (!strcmp(a->kind, "home")) {
		atltv_desktop_home();
	} else if (!strcmp(a->kind, "inputs")) {
		atltv_desktop_inputs();
	} else if (!strcmp(a->kind, "display")) {
		atltv_desktop_display(a->a != 0);
	} else if (!strcmp(a->kind, "memory")) {
		atltv_desktop_low_memory((int)a->a);
	} else if (!strcmp(a->kind, "uinput") && getenv("UINPUT")) {
		load_uinput(desktop, getenv("UINPUT"), elapsed(desktop));
	}
}

/* Runs the lines "<action> <a> <b> [text]" that arrived in the FIFO. */
static void run_live_actions(struct desktop *desktop)
{
	ssize_t got = read(desktop->live_actions, desktop->live + desktop->live_length, sizeof(desktop->live) - 1 - desktop->live_length);
	if (got <= 0)
		return;
	desktop->live_length += got;
	desktop->live[desktop->live_length] = 0;
	char *line = desktop->live, *end;
	while ((end = strchr(line, '\n'))) {
		*end = 0;
		struct action a = {0};
		if (sscanf(line, "%7s %f %f %63[^\n]", a.kind, &a.a, &a.b, a.text) >= 1)
			run_action(desktop, &a);
		line = end + 1;
	}
	desktop->live_length = strlen(line);
	memmove(desktop->live, line, desktop->live_length + 1);
}

static void dispatch(void *ctx, int readable)
{
	struct desktop *desktop = ctx;
	(void)readable;
	while (desktop->next_action < desktop->action_count && desktop->actions[desktop->next_action].ms <= elapsed(desktop))
		run_action(desktop, &desktop->actions[desktop->next_action++]);
	if (desktop->live_actions)
		run_live_actions(desktop);
	run_uinput(desktop);
}

static void swap(void *ctx)
{
	struct desktop *desktop = ctx;
	glFinish();
	if (desktop->dump_every_ms && elapsed(desktop) >= desktop->next_dump_ms) {
		dump(desktop);
		desktop->next_dump_ms += desktop->dump_every_ms;
	}
}

static int should_quit(void *ctx)
{
	struct desktop *desktop = ctx;
	return elapsed(desktop) >= desktop->seconds * 1000;
}

static void load_actions(struct desktop *desktop, const char *path)
{
	struct stat st;
	if (!stat(path, &st) && S_ISFIFO(st.st_mode)) {
		desktop->live_actions = open(path, O_RDWR | O_NONBLOCK | O_CLOEXEC);
		return;
	}
	FILE *f = fopen(path, "r");
	if (!f)
		return;
	char line[256];
	while (desktop->action_count < 1024 && fgets(line, sizeof(line), f)) {
		struct action *a = &desktop->actions[desktop->action_count];
		if (sscanf(line, "%ld %7s %f %f %63[^\n]", &a->ms, a->kind, &a->a, &a->b, a->text) >= 2)
			desktop->action_count++;
	}
	fclose(f);
}

static int init_egl(struct desktop *desktop)
{
	desktop->display = eglGetPlatformDisplay(EGL_PLATFORM_SURFACELESS_MESA, EGL_DEFAULT_DISPLAY, NULL);
	if (!eglInitialize(desktop->display, NULL, NULL))
		return 0;
	eglBindAPI(EGL_OPENGL_ES_API);
	EGLint config_attrs[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_NONE};
	EGLConfig config;
	EGLint count = 0;
	if (!eglChooseConfig(desktop->display, config_attrs, &config, 1, &count) || !count)
		return 0;
	EGLint context_attrs[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
	desktop->context = eglCreateContext(desktop->display, config, EGL_NO_CONTEXT, context_attrs);
	if (!eglMakeCurrent(desktop->display, EGL_NO_SURFACE, EGL_NO_SURFACE, desktop->context))
		return 0;
	GLuint fbo, color, depth;
	glGenFramebuffers(1, &fbo);
	glBindFramebuffer(GL_FRAMEBUFFER, fbo);
	glGenRenderbuffers(1, &color);
	glBindRenderbuffer(GL_RENDERBUFFER, color);
	glRenderbufferStorage(GL_RENDERBUFFER, GL_RGBA8_OES, desktop->host.width, desktop->host.height);
	glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_RENDERBUFFER, color);
	glGenRenderbuffers(1, &depth);
	glBindRenderbuffer(GL_RENDERBUFFER, depth);
	glRenderbufferStorage(GL_RENDERBUFFER, GL_DEPTH24_STENCIL8_OES, desktop->host.width, desktop->host.height);
	glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, GL_RENDERBUFFER, depth);
	glFramebufferRenderbuffer(GL_FRAMEBUFFER, GL_STENCIL_ATTACHMENT, GL_RENDERBUFFER, depth);
	fprintf(stderr, "desktop: GL %s, framebuffer status %#x\n", glGetString(GL_RENDERER), glCheckFramebufferStatus(GL_FRAMEBUFFER));
	return 1;
}

// As an Android app process, System.exit runs the Java shutdown hooks and then ends without the libc exit handlers.
static void exit_hook(jint status)
{
	fprintf(stderr, "desktop: VM exiting with result code %d, cleanup skipped\n", status);
	fflush(stdout);
	_exit(status);
}

static char *option(const char *prefix, const char *value)
{
	char *out;
	if (asprintf(&out, "%s%s", prefix, value) < 0)
		exit(1);
	return out;
}

static const char *env_or(const char *name, const char *fallback)
{
	const char *value = getenv(name);
	return value && *value ? value : fallback;
}

int main(int argc, char **argv)
{
	if (argc < 5) {
		fprintf(stderr, "usage: %s <framework class path> <apk>[:<split apk>...] <data dir> <library path> [seconds]\n", argv[0]);
		return 2;
	}
	static struct desktop desktop;
	desktop.host.width = atoi(env_or("WIDTH", "1920"));
	desktop.host.height = atoi(env_or("HEIGHT", "1080"));
	desktop.seconds = argc > 5 ? atol(argv[5]) : 20;
	desktop.dump_dir = env_or("DUMP_DIR", ".");
	desktop.dump_every_ms = atol(env_or("DUMP_EVERY_MS", "0"));
	desktop.next_dump_ms = desktop.dump_every_ms;
	if (getenv("ACTIONS"))
		load_actions(&desktop, getenv("ACTIONS"));
	desktop.host.ctx = &desktop;
	desktop.host.fd = eventfd(0, EFD_CLOEXEC);
	desktop.host.prepare = prepare;
	desktop.host.dispatch = dispatch;
	desktop.host.swap = swap;
	desktop.host.should_quit = should_quit;
	desktop.host.input_devices = input_devices;
	desktop.host.apk = argv[2];
	desktop.host.data_dir = argv[3];
	desktop.host.font_dir = getenv("FONT_DIR");
	atltv_set_keep_screen_on(keep_screen_on);
	if (getenv("KEYBOARD")) {
		struct atltv_keyboard keyboard = {&desktop, keyboard_show, keyboard_hide, keyboard_cursor, keyboard_reset, keyboard_return_key, keyboard_surrounding};
		atltv_set_keyboard(&keyboard);
	}

	if (!init_egl(&desktop)) {
		fprintf(stderr, "desktop: EGL setup failed\n");
		return 1;
	}

	JavaVMOption options[20];
	int n = 0;
	// Android has the framework in the boot class path, so Class.forName of a core class finds it.
	char *framework = strndup(argv[1], strcspn(argv[1], ":"));
	options[n++].optionString = option("-Xbootclasspath/a:", framework);
	options[n++].optionString = option("-Djava.class.path=", argv[1]);
	options[n++].optionString = option("-Datl.app.class.path=", argv[2]);
	options[n++].optionString = option("-Djava.library.path=", argv[4]);
	options[n++].optionString = option("-Datl.app.library.path=", argv[4]);
	if (getenv("BIONIC_LD_LIBRARY_PATH"))
		options[n++].optionString = option("-Datl.app.library.dir=", getenv("BIONIC_LD_LIBRARY_PATH"));
	options[n++].optionString = option("-Datl.font.dir=", desktop.host.font_dir ? desktop.host.font_dir : "");
	for (char *extra = getenv("ART_OPTIONS") ? strdup(getenv("ART_OPTIONS")) : NULL, *tok = extra ? strtok(extra, " ") : NULL; tok && n < 19; tok = strtok(NULL, " "))
		options[n++].optionString = tok;
	options[n].optionString = "exit";
	options[n++].extraInfo = (void *)exit_hook;
	JavaVMInitArgs args = {JNI_VERSION_1_6, n, options, JNI_FALSE};
	JavaVM *vm;
	JNIEnv *env;
	if (JNI_CreateJavaVM(&vm, (void **)&env, &args) != JNI_OK) {
		fprintf(stderr, "desktop: JNI_CreateJavaVM failed\n");
		return 1;
	}
	desktop.start_ms = now_ms();
	int status = atltv_main(env, &desktop.host);
	fprintf(stderr, "desktop: atltv_main returned %d after %ld ms\n", status, elapsed(&desktop));
	if (getenv("DESTROY_LIMIT_MS")) {
		long limit = atol(getenv("DESTROY_LIMIT_MS")), start = now_ms();
		vm->DetachCurrentThread();
		jint code = vm->DestroyJavaVM();
		long took = now_ms() - start;
		fprintf(stderr, "desktop: DestroyJavaVM returned %d after %ld ms\n", code, took);
		if (took > limit)
			fprintf(stderr, "desktop: the shutdown is over the limit of %ld ms\n", limit);
	}
	// Threads of ART still run, so the libc exit handlers must not free the data of the libraries.
	fflush(stdout);
	_exit(status);
}
