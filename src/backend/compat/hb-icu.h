#pragma once
#include <hb.h>
#include <unicode/uscript.h>

static inline hb_unicode_funcs_t *hb_icu_get_unicode_funcs(void)
{
	return hb_unicode_funcs_get_default();
}

static inline hb_script_t hb_icu_script_to_script(UScriptCode script)
{
	return script == USCRIPT_INVALID_CODE ? HB_SCRIPT_INVALID : hb_script_from_string(uscript_getShortName(script), -1);
}
