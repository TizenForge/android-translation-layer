#pragma once

// system_fonts.cpp of Android reads the XML file of the fonts only when the process has no font map. The backend always has one.
#include <cstdint>
#include <unordered_set>

#define BAD_CAST (const xmlChar *)

typedef unsigned char xmlChar;
struct xmlNode {
	const xmlChar *name;
	xmlNode *children, *next, *parent;
	xmlNode *xmlChildrenNode;
};
struct xmlDoc;

inline void xmlFree(void *) {}
inline void xmlFreeDoc(xmlDoc *) {}
inline bool xmlStrEqual(const xmlChar *, const xmlChar *) { return false; }
inline int xmlStrlen(const xmlChar *) { return 0; }
inline xmlChar *xmlNodeListGetString(xmlDoc *, xmlNode *, int) { return nullptr; }
inline xmlChar *xmlGetProp(xmlNode *, const xmlChar *) { return nullptr; }
inline xmlNode *xmlDocGetRootElement(xmlDoc *) { return nullptr; }
inline xmlDoc *xmlReadFile(const char *, const char *, int) { return nullptr; }
