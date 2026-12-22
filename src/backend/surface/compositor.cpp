#include <algorithm>
#include <atomic>

#include <SkRRect.h>
#include <SkSurface.h>

#include "backend.h"
#include "backend_state.h"
#include "surface/surface.h"
#include "hwui/host.h"

using namespace surface;

namespace {

std::atomic<bool> wanted{true};
std::mutex after_mutex;
std::vector<std::function<void()>> after;

struct Crop {
	SkMatrix matrix;
	SkRect rect;
	float radius;
};

// A copy of a visible layer, so the renderer draws the windows without the lock.
struct Node {
	SkMatrix matrix;
	std::vector<Crop> crops;
	float alpha = 1;
	SkISize size{0, 0};
	sk_sp<SkImage> image;
	std::function<void(SkCanvas *)> draw;
	SkColor4f color;
	bool is_color = false;
	std::vector<Node> below, above;

	bool has_content() const { return image || draw || is_color; }
	bool empty() const { return !has_content() && below.empty() && above.empty(); }
};

// The position, the crops and the alpha come from the parents, and only the order comes from the relative layer.
bool place(const Layer *layer, Node &node)
{
	std::vector<const Layer *> chain;
	for (const Layer *l = layer; l; l = l->parent)
		chain.push_back(l);
	if (chain.back() != display_root.get())
		return false;
	for (auto it = chain.rbegin(); it != chain.rend(); ++it) {
		const Layer &l = **it;
		if (l.hidden)
			return false;
		node.matrix.preConcat(SkMatrix::MakeAll(l.matrix[0], l.matrix[2], l.x, l.matrix[1], l.matrix[3], l.y, 0, 0, 1));
		node.alpha *= l.alpha;
		if (!l.crop.isEmpty())
			node.crops.push_back({node.matrix, SkRect::Make(l.crop), l.corner_radius});
		else if (l.corner_radius > 0 && l.queue)
			node.crops.push_back({node.matrix, SkRect::MakeIWH(l.queue->width, l.queue->height), l.corner_radius});
	}
	return node.alpha > 0;
}

Node copy_layer(const Layer *layer, int depth)
{
	Node node;
	if (place(layer, node)) {
		if (layer->kind == LayerKind::color) {
			node.is_color = true;
			node.color = layer->color;
		} else if (layer->kind == LayerKind::buffer && layer->queue) {
			node.size = {layer->queue->width, layer->queue->height};
			node.image = layer->queue->image;
			node.draw = layer->queue->draw;
		}
	}
	if (depth > 64)
		return node;
	std::vector<const Layer *> order;
	for (const sk_sp<Layer> &child : layer->children)
		if (!child->relative)
			order.push_back(child.get());
	order.insert(order.end(), layer->relatives.begin(), layer->relatives.end());
	std::stable_sort(order.begin(), order.end(), [](const Layer *a, const Layer *b) { return a->z < b->z; });
	for (const Layer *child : order) {
		Node copy = copy_layer(child, depth + 1);
		if (!copy.empty())
			(child->z < 0 ? node.below : node.above).push_back(std::move(copy));
	}
	return node;
}

void clip_to(SkCanvas *canvas, const Node &node, const SkMatrix &base)
{
	for (const Crop &crop : node.crops) {
		canvas->setMatrix(SkMatrix::Concat(base, crop.matrix));
		if (crop.radius > 0)
			canvas->clipRRect(SkRRect::MakeRectXY(crop.rect, crop.radius, crop.radius), true);
		else
			canvas->clipRect(crop.rect);
	}
	canvas->setMatrix(SkMatrix::Concat(base, node.matrix));
}

struct Composer {
	SkCanvas *canvas;
	SkMatrix base;
	bool video_below;
	bool drawn = false;

	void content(const Node &node, SkBlendMode mode)
	{
		SkAutoCanvasRestore restore(canvas, true);
		clip_to(canvas, node, base);
		SkPaint paint;
		paint.setBlendMode(mode);
		paint.setAlphaf(node.alpha);
		if (node.is_color) {
			SkColor4f color = node.color;
			color.fA = node.alpha;
			paint.setColor4f(color, nullptr);
			canvas->drawPaint(paint);
			return;
		}
		SkRect bounds = SkRect::Make(node.size);
		if (node.image) {
			canvas->drawImageRect(node.image, bounds, SkSamplingOptions(SkFilterMode::kLinear), &paint);
			return;
		}
		canvas->clipRect(bounds);
		// A window can clear its pixels for a hole, and this must not reach the windows below it.
		if (mode != SkBlendMode::kSrcOver || node.alpha < 1 || drawn)
			canvas->saveLayer(&bounds, &paint);
		node.draw(canvas);
	}

	void behind(const Node &node)
	{
		for (auto it = node.above.rbegin(); it != node.above.rend(); ++it)
			behind(*it);
		if (node.has_content() && !(node.is_color && video_below))
			content(node, SkBlendMode::kDstOver);
		for (auto it = node.below.rbegin(); it != node.below.rend(); ++it)
			behind(*it);
	}

	static bool any_content(const std::vector<Node> &nodes)
	{
		return std::any_of(nodes.begin(), nodes.end(), [](const Node &node) { return node.has_content() || any_content(node.below) || any_content(node.above); });
	}

	/* A window has holes over its surfaces with a negative order. The first window draws straight to the empty screen,
	   and its surfaces go behind it. A later window needs a layer of its own for that. */
	void window(const Node &node)
	{
		if (!node.draw || !any_content(node.below)) {
			for (const Node &child : node.below)
				window(child);
			if (node.has_content()) {
				content(node, SkBlendMode::kSrcOver);
				drawn = true;
			}
		} else {
			int saved = canvas->getSaveCount();
			if (drawn)
				canvas->saveLayer(nullptr, nullptr);
			bool others = drawn;
			drawn = false;
			content(node, SkBlendMode::kSrcOver);
			for (auto it = node.below.rbegin(); it != node.below.rend(); ++it)
				behind(*it);
			drawn = true;
			if (others)
				canvas->restoreToCount(saved);
		}
		for (const Node &child : node.above)
			window(child);
	}
};

Node screen()
{
	std::lock_guard guard(surface::lock);
	return display_root ? copy_layer(display_root.get(), 0) : Node{};
}

void draw_screen(SkCanvas *canvas, const Node &node, bool video_below)
{
	SkAutoCanvasRestore restore(canvas, true);
	canvas->clear(SK_ColorTRANSPARENT);
	Composer composer{canvas, canvas->getTotalMatrix(), video_below};
	composer.window(node);
	canvas->resetMatrix();
	if (!video_below) {
		SkPaint black;
		black.setColor(SK_ColorBLACK);
		black.setBlendMode(SkBlendMode::kDstOver);
		canvas->drawPaint(black);
	}
}

sk_sp<SkImage> draw_image(int width, int height, const std::function<void(SkCanvas *)> &draw)
{
	SkImageInfo info = SkImageInfo::MakeN32Premul(width, height, SkColorSpace::MakeSRGB());
	sk_sp<SkSurface> target = SkSurface::MakeRenderTarget(backend.gr.get(), SkBudgeted::kYes, info);
	if (!target)
		return nullptr;
	target->getCanvas()->clear(SK_ColorTRANSPARENT);
	draw(target->getCanvas());
	return target->makeImageSnapshot();
}

}

namespace surface {

bool composite_wanted() { return wanted.load(); }

// Claim requests and callbacks before taking the layer snapshot. A buffer
// posted after the snapshot must still trigger the next frame, and its
// completion callback must not run for the old image.
static std::vector<std::function<void()>> begin_composite()
{
	std::lock_guard guard(after_mutex);
	wanted = false;
	std::vector<std::function<void()>> finished;
	finished.swap(after);
	return finished;
}

void skip_composite()
{
	for (const auto &work : begin_composite())
		work();
}

bool composite(SkCanvas *canvas, int width, int height, bool video_below)
{
	bool &shown = backend.app_shown;
	auto finished = begin_composite();
	Node node = screen();
	// The starting window stays until a window of the app has content.
	shown |= !node.empty();
	// The compositor of the TV shows a hidden window only after a new buffer, or after 4 s without one.
	bool starting = !shown && backend.hidden;
	if (shown) {
		backend.starting_window.reset();
		draw_screen(canvas, node, video_below);
	} else if (starting) {
		canvas->clear(SK_ColorBLACK);
		if (backend.starting_window)
			canvas->drawPicture(backend.starting_window);
	}
	for (const auto &work : finished)
		work();
	return shown || starting;
}

sk_sp<SkImage> image_of(BufferQueue &queue)
{
	std::function<void(SkCanvas *)> draw;
	int width, height;
	{
		std::lock_guard guard(lock);
		if (!queue.draw)
			return queue.image;
		draw = queue.draw;
		width = queue.width;
		height = queue.height;
	}
	return draw_image(width, height, draw);
}

sk_sp<SkImage> screenshot()
{
	Node node = screen();
	return draw_image(backend.host->width, backend.host->height, [&](SkCanvas *canvas) { draw_screen(canvas, node, false); });
}

}

namespace atl {

bool on_render_thread() { return on_main_thread(); }
void wake_render_thread() { wake(); }
sk_sp<GrDirectContext> gr_context() { return backend.gr; }

void request_composite()
{
	wanted = true;
	wake();
}

void after_composite(std::function<void()> work)
{
	{
		std::lock_guard guard(after_mutex);
		after.push_back(std::move(work));
		wanted = true;
	}
	wake();
}

void set_window_content(ANativeWindow *window, std::function<void(SkCanvas *)> draw) { queue_of(window)->set_draw(std::move(draw)); }

sk_sp<SkImage> window_image(ANativeWindow *window) { return image_of(*queue_of(window)); }

sk_sp<SkImage> video_image(ANativeWindow *window, int width, int height)
{
	if (!surface::on_display(window))
		return nullptr;
	sk_sp<SkImage> image;
	atltv_video_picture(
	    width, height,
	    [](void *ctx, const uint8_t *rgba, int width, int height) {
		    SkImageInfo info = SkImageInfo::Make(width, height, kRGBA_8888_SkColorType, kOpaque_SkAlphaType, SkColorSpace::MakeSRGB());
		    *static_cast<sk_sp<SkImage> *>(ctx) = SkImage::MakeRasterCopy(SkPixmap(info, rgba, info.minRowBytes()));
	    },
	    &image);
	return image;
}

}
