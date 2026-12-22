#pragma once

#include <stdarg.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef char gchar;
typedef unsigned short gunichar2;

static inline void g_free(void *p) { free(p); }

static inline gchar *g_strdup_printf(const char *fmt, ...)
{
	va_list args;
	char *out = NULL;
	va_start(args, fmt);
	if (vasprintf(&out, fmt, args) < 0)
		out = NULL;
	va_end(args);
	return out;
}

/* Resource names are ASCII in practice; other code units become '?'. */
static inline gchar *g_utf16_to_utf8(const gunichar2 *str, long len, long *read, long *written, void **error)
{
	gchar *out = (gchar *)malloc(len + 1);
	for (long i = 0; i < len; i++)
		out[i] = str[i] < 0x80 ? (gchar)str[i] : '?';
	out[len] = 0;
	(void)read;
	(void)written;
	(void)error;
	return out;
}
