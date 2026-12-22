#include <cinttypes>
#include <cstring>
#include <map>

#include "backend.h"
#include "ndk/media_format.h"

/* The AMediaFormat of libmediandk. As the AMessage of Android, it keeps one typed value for each name in the order of the first set. */

enum class FormatType { int32, int64, size, floating, doubling, rect, string, buffer };

struct FormatEntry {
	std::string name;
	FormatType type;
	int64_t integer = 0;
	double real = 0;
	int32_t rect[4] = {};
	std::string text;
	std::shared_ptr<std::vector<uint8_t>> data;
};

struct AMediaFormat {
	std::vector<FormatEntry> entries;
	std::map<std::string, std::string> strings;
	std::string debug;
};

static FormatEntry &entry(AMediaFormat *format, const char *name, FormatType type)
{
	for (auto &e : format->entries) {
		if (e.name == name) {
			e = FormatEntry{name, type};
			return e;
		}
	}
	return format->entries.emplace_back(FormatEntry{name, type});
}

static const FormatEntry *find(const AMediaFormat *format, const char *name, FormatType type)
{
	for (auto &e : format->entries)
		if (e.name == name)
			return e.type == type ? &e : nullptr;
	return nullptr;
}

EXPORT AMediaFormat *AMediaFormat_new() { return new AMediaFormat; }

EXPORT int AMediaFormat_delete(AMediaFormat *format)
{
	delete format;
	return 0;
}

EXPORT void AMediaFormat_clear(AMediaFormat *format) { format->entries.clear(); }

EXPORT int AMediaFormat_copy(AMediaFormat *to, AMediaFormat *from)
{
	if (!to || !from)
		return media_error_invalid_parameter;
	auto entries = to == from ? std::vector<FormatEntry>() : from->entries;
	to->entries = std::move(entries);
	return 0;
}

EXPORT const char *AMediaFormat_toString(AMediaFormat *format)
{
	std::string out;
	char value[160];
	for (auto &e : format->entries) {
		if (!out.empty())
			out += ", ";
		switch (e.type) {
		case FormatType::int32: snprintf(value, sizeof value, "int32(%" PRId32 ")", (int32_t)e.integer); break;
		case FormatType::int64: snprintf(value, sizeof value, "int64(%" PRId64 ")", e.integer); break;
		case FormatType::size: snprintf(value, sizeof value, "size_t(%zu)", (size_t)e.integer); break;
		case FormatType::floating: snprintf(value, sizeof value, "float(%f)", e.real); break;
		case FormatType::doubling: snprintf(value, sizeof value, "double(%f)", e.real); break;
		case FormatType::rect: snprintf(value, sizeof value, "Rect(%" PRId32 ", %" PRId32 ", %" PRId32 ", %" PRId32 ")", e.rect[0], e.rect[1], e.rect[2], e.rect[3]); break;
		case FormatType::string: value[0] = 0; break;
		case FormatType::buffer: snprintf(value, sizeof value, "data"); break;
		}
		out += e.name + ": " + (e.type == FormatType::string ? "string(" + e.text + ")" : value);
	}
	format->debug = out + "}";
	return format->debug.c_str();
}

EXPORT bool AMediaFormat_getInt32(AMediaFormat *format, const char *name, int32_t *out)
{
	auto e = find(format, name, FormatType::int32);
	if (e)
		*out = (int32_t)e->integer;
	return e;
}

EXPORT bool AMediaFormat_getInt64(AMediaFormat *format, const char *name, int64_t *out)
{
	auto e = find(format, name, FormatType::int64);
	if (e)
		*out = e->integer;
	return e;
}

EXPORT bool AMediaFormat_getSize(AMediaFormat *format, const char *name, size_t *out)
{
	auto e = find(format, name, FormatType::size);
	if (e)
		*out = (size_t)e->integer;
	return e;
}

EXPORT bool AMediaFormat_getFloat(AMediaFormat *format, const char *name, float *out)
{
	auto e = find(format, name, FormatType::floating);
	if (e)
		*out = (float)e->real;
	return e;
}

EXPORT bool AMediaFormat_getDouble(AMediaFormat *format, const char *name, double *out)
{
	auto e = find(format, name, FormatType::doubling);
	if (e)
		*out = e->real;
	return e;
}

EXPORT bool AMediaFormat_getRect(AMediaFormat *format, const char *name, int32_t *left, int32_t *top, int32_t *right, int32_t *bottom)
{
	auto e = find(format, name, FormatType::rect);
	if (!e)
		return false;
	*left = e->rect[0];
	*top = e->rect[1];
	*right = e->rect[2];
	*bottom = e->rect[3];
	return true;
}

EXPORT bool AMediaFormat_getBuffer(AMediaFormat *format, const char *name, void **data, size_t *size)
{
	auto e = find(format, name, FormatType::buffer);
	if (!e)
		return false;
	*data = e->data->data();
	*size = e->data->size();
	return true;
}

// Android keeps the result until the next getString of the same name, also after a set, a clear or a copy.
EXPORT bool AMediaFormat_getString(AMediaFormat *format, const char *name, const char **out)
{
	format->strings.erase(name);
	auto e = find(format, name, FormatType::string);
	if (!e)
		return false;
	*out = format->strings.emplace(name, e->text).first->second.c_str();
	return true;
}

EXPORT void AMediaFormat_setInt32(AMediaFormat *format, const char *name, int32_t value) { entry(format, name, FormatType::int32).integer = value; }

EXPORT void AMediaFormat_setInt64(AMediaFormat *format, const char *name, int64_t value) { entry(format, name, FormatType::int64).integer = value; }

EXPORT void AMediaFormat_setSize(AMediaFormat *format, const char *name, size_t value) { entry(format, name, FormatType::size).integer = (int64_t)value; }

EXPORT void AMediaFormat_setFloat(AMediaFormat *format, const char *name, float value) { entry(format, name, FormatType::floating).real = value; }

EXPORT void AMediaFormat_setDouble(AMediaFormat *format, const char *name, double value) { entry(format, name, FormatType::doubling).real = value; }

EXPORT void AMediaFormat_setRect(AMediaFormat *format, const char *name, int32_t left, int32_t top, int32_t right, int32_t bottom)
{
	auto &e = entry(format, name, FormatType::rect);
	e.rect[0] = left;
	e.rect[1] = top;
	e.rect[2] = right;
	e.rect[3] = bottom;
}

EXPORT void AMediaFormat_setString(AMediaFormat *format, const char *name, const char *value) { entry(format, name, FormatType::string).text = value; }

EXPORT void AMediaFormat_setBuffer(AMediaFormat *format, const char *name, const void *data, size_t size)
{
	auto bytes = static_cast<const uint8_t *>(data);
	entry(format, name, FormatType::buffer).data = std::make_shared<std::vector<uint8_t>>(bytes, bytes + size);
}
