#pragma once

#include <cerrno>

typedef enum {
	SP_DEFAULT = -1,
	SP_BACKGROUND = 0,
	SP_FOREGROUND = 1,
	SP_SYSTEM = 2,
	SP_AUDIO_APP = 3,
	SP_AUDIO_SYS = 4,
	SP_TOP_APP = 5,
	SP_RT_APP = 6,
	SP_RESTRICTED = 7,
	SP_FOREGROUND_WINDOW = 8,
	SP_CNT,
	SP_MAX = SP_CNT - 1,
	SP_SYSTEM_DEFAULT = SP_FOREGROUND,
} SchedPolicy;

static inline bool cpusets_enabled() { return false; }
static inline int get_sched_policy(int, SchedPolicy *policy)
{
	*policy = SP_TOP_APP;
	return 0;
}
static inline const char *get_sched_policy_profile_name(SchedPolicy) { return ""; }
static inline const char *get_cpuset_policy_profile_name(SchedPolicy) { return ""; }
