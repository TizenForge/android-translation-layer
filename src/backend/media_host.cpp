#include <elf.h>
#include <link.h>
#include <sys/mman.h>
#include <unistd.h>

#include <cstdarg>
#include <cstring>

#include "backend.h"
#include "hwui/host.h"

/* The media functions of struct atltv_backend. */

void media_log(const char *line) { LOG("%s", line); }

const char *media_data_dir() { return app_data_dir(); }

void media_surface(uint32_t *surface, int *width, int *height)
{
	atltv_host *host = backend_host();
	*surface = host->video_surface;
	*width = host->width;
	*height = host->height;
}

void media_composite() { atl::request_composite(); }

void media_started() { on_media_started(); }

bool media_muted() { return audio_muted(); }

namespace {

// Rust cannot define a variadic function, so the replacement of __dlog_print stays here.
int player_dlog(int, int prio, const char *tag, const char *fmt, ...)
{
	char text[1024];
	va_list args;
	va_start(args, fmt);
	vsnprintf(text, sizeof text, fmt, args);
	va_end(args);
	LOG("dlog %d %s: %s", prio, tag ? tag : "", text);
	return 0;
}

size_t relocation_symbol(uintptr_t info)
{
#if UINTPTR_MAX == 0xffffffff
	return ELF32_R_SYM(info);
#else
	return ELF64_R_SYM(info);
#endif
}

template <typename Rel> void patch_relocations(uintptr_t base, const Rel *rel, size_t size, const ElfW(Sym) *symbols, const char *strings)
{
	for (size_t i = 0; i < size / sizeof(Rel); i++) {
		if (strcmp(strings + symbols[relocation_symbol(rel[i].r_info)].st_name, "__dlog_print") != 0)
			continue;
		auto *slot = reinterpret_cast<void **>(base + rel[i].r_offset);
		long page = sysconf(_SC_PAGESIZE);
		void *start = reinterpret_cast<void *>(reinterpret_cast<uintptr_t>(slot) & ~(uintptr_t)(page - 1));
		mprotect(start, page, PROT_READ | PROT_WRITE);
		*slot = reinterpret_cast<void *>(player_dlog);
	}
}

int hook_object(struct dl_phdr_info *info, size_t, void *)
{
	const char *name = info->dlpi_name ? info->dlpi_name : "";
	if (!strstr(name, "esplusplayer") && !strstr(name, "espplayer-core") && !strstr(name, "trackrenderer") && !strstr(name, "libmixer"))
		return 0;
	uintptr_t base = info->dlpi_addr;
	for (int i = 0; i < info->dlpi_phnum; i++) {
		if (info->dlpi_phdr[i].p_type != PT_DYNAMIC)
			continue;
		auto *dyn = reinterpret_cast<const ElfW(Dyn) *>(base + info->dlpi_phdr[i].p_vaddr);
		uintptr_t symtab = 0, strtab = 0, jmprel = 0, rel = 0;
		size_t pltrelsz = 0, relsz = 0;
		for (; dyn->d_tag != DT_NULL; dyn++) {
			switch (dyn->d_tag) {
			case DT_SYMTAB: symtab = dyn->d_un.d_ptr; break;
			case DT_STRTAB: strtab = dyn->d_un.d_ptr; break;
			case DT_JMPREL: jmprel = dyn->d_un.d_ptr; break;
			case DT_PLTRELSZ: pltrelsz = dyn->d_un.d_val; break;
#if defined(__arm__) || defined(__i386__)
			case DT_REL: rel = dyn->d_un.d_ptr; break;
			case DT_RELSZ: relsz = dyn->d_un.d_val; break;
#else
			case DT_RELA: rel = dyn->d_un.d_ptr; break;
			case DT_RELASZ: relsz = dyn->d_un.d_val; break;
#endif
			}
		}
		auto fix = [&](uintptr_t p) { return p < base ? p + base : p; };
		auto *symbols = reinterpret_cast<const ElfW(Sym) *>(fix(symtab));
		auto *strings = reinterpret_cast<const char *>(fix(strtab));
#if defined(__arm__) || defined(__i386__)
		using Rel = ElfW(Rel);
#else
		using Rel = ElfW(Rela);
#endif
		if (jmprel)
			patch_relocations(base, reinterpret_cast<const Rel *>(fix(jmprel)), pltrelsz, symbols, strings);
		if (rel)
			patch_relocations(base, reinterpret_cast<const Rel *>(fix(rel)), relsz, symbols, strings);
		LOG("media: player log of %s goes to this log", name);
	}
	return 0;
}

}

void media_hook_player_log() { dl_iterate_phdr(hook_object, nullptr); }
