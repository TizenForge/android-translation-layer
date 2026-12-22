#pragma once

#include <sys/types.h>

#include <string>
#include <vector>

// A TV app has no control groups of its own.
static inline bool SetTaskProfiles(int, const std::vector<std::string> &, bool = false) { return true; }
static inline bool SetProcessProfiles(uid_t, pid_t, const std::vector<std::string> &) { return true; }
static inline bool CgroupGetAttributePath(const std::string &, std::string *) { return false; }
static inline int createProcessGroup(uid_t, int, bool = false) { return 0; }
static inline int killProcessGroup(uid_t, int, int) { return 0; }
static inline void removeAllProcessGroups() {}
