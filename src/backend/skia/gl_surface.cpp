#include <GLES2/gl2.h>

#include <GrBackendSurface.h>
#include <SkColorSpace.h>
#include <gl/GrGLInterface.h>

#include "backend_state.h"

bool init_gl()
{
	backend.gr = GrDirectContext::MakeGL(GrGLMakeNativeInterface());
	if (!backend.gr) {
		LOG("Skia: no GL context");
		return false;
	}
	GLint fbo = 0, stencil = 0;
	glGetIntegerv(GL_FRAMEBUFFER_BINDING, &fbo);
	glGetIntegerv(GL_STENCIL_BITS, &stencil);
	GrGLFramebufferInfo info{(GrGLuint)fbo, 0x8058 /* GL_RGBA8 */};
	GrBackendRenderTarget target(backend.host->width, backend.host->height, 0, stencil, info);
	backend.surface = SkSurface::MakeFromBackendRenderTarget(backend.gr.get(), target, kBottomLeft_GrSurfaceOrigin, kRGBA_8888_SkColorType, nullptr, nullptr);
	if (!backend.surface) {
		LOG("Skia: cannot wrap framebuffer %d", fbo);
		return false;
	}
	LOG("Skia: GL surface %dx%d on framebuffer %d, %d stencil bits", backend.host->width, backend.host->height, fbo, stencil);
	return true;
}
