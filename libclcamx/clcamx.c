// SPDX-License-Identifier: Apache-2.0
/*
 * libCLcamx.so - OpenCL import shim for the legacy Xiaomi CamX GPU node
 * (vendor/lib64/camera/components/com.qti.node.gpu.so, whose "libOpenCL"
 * library name is patched to "libCLcamx").
 *
 * The node imports NV12 camera buffers with clCreateImage(QCOM NV12 parent,
 * ION host pointer, row/slice pitch 0) and then creates Y/UV child images.
 * The Adreno driver (V@0762.45) lays such an import out as native Venus
 * NV12 (pitch ALIGN(w,128), UV at pitch * ALIGN(h,32)) and ignores explicit
 * pitches, while CamX and gralloc use the Xiaomi NV12_512 layout (pitch
 * ALIGN(w,512), UV at pitch * ALIGN(h,512)). Preview chroma then lands where
 * nobody reads it (green preview). Importing the parent and its children at
 * the padded 512 size gives the gralloc layout.
 *
 * Every other entry point resolves through DT_NEEDED libOpenCL.so, so dlsym()
 * on this library's handle finds the real implementation.
 */
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <unistd.h>

#include <CL/cl.h>

#define NV12_PARENT	0x4133
#define NV12_Y		0x4134
#define NV12_UV		0x4135
#define ION_HOST_PTR	0x40a8
#define EXT_HOST_PTR	(1u << 29)
#define MAX_TRACK	256

struct ext_host_ptr {
	cl_uint alloc_type;
	cl_uint cache_policy;
};

struct ion_host_ptr {
	struct ext_host_ptr ext;
	int fd;
	void *host_ptr;
};

typedef cl_mem (*create_image_t)(cl_context, cl_mem_flags,
		const cl_image_format *, const cl_image_desc *, void *, cl_int *);
typedef cl_int (*release_t)(cl_mem);
typedef int (*logp_t)(int, const char *, const char *, ...);

static create_image_t real_create;
static release_t real_release;
static logp_t logp;
static void *libcl;
static pthread_once_t once = PTHREAD_ONCE_INIT;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static struct {
	cl_mem mem;
	size_t w, h;
} track[MAX_TRACK];

#define LOG(...) do { if (logp) logp(4, "CLcamx", __VA_ARGS__); } while (0)

static void init(void)
{
	libcl = dlopen("libOpenCL.so", RTLD_NOW);
	if (libcl) {
		real_create = (create_image_t)dlsym(libcl, "clCreateImage");
		real_release = (release_t)dlsym(libcl, "clReleaseMemObject");
	}
	logp = (logp_t)dlsym(dlopen("liblog.so", RTLD_NOW), "__android_log_print");
}

static size_t align(size_t v, size_t a)
{
	return (v + a - 1) / a * a;
}

static void track_add(cl_mem mem, size_t w, size_t h)
{
	int i;

	pthread_mutex_lock(&lock);
	for (i = 0; i < MAX_TRACK; i++) {
		if (!track[i].mem) {
			track[i].mem = mem;
			track[i].w = w;
			track[i].h = h;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	if (i == MAX_TRACK)
		LOG("track table full");
}

static int track_get(cl_mem mem, size_t *w, size_t *h)
{
	int i, found = 0;

	pthread_mutex_lock(&lock);
	for (i = 0; i < MAX_TRACK; i++) {
		if (mem && track[i].mem == mem) {
			*w = track[i].w;
			*h = track[i].h;
			found = 1;
			break;
		}
	}
	pthread_mutex_unlock(&lock);
	return found;
}

cl_mem clCreateImage(cl_context ctx, cl_mem_flags flags,
		const cl_image_format *fmt, const cl_image_desc *desc,
		void *host_ptr, cl_int *err)
{
	cl_image_desc d;
	size_t pw, ph, need;
	off_t size;
	cl_mem mem;

	pthread_once(&once, init);
	if (!real_create) {
		if (err)
			*err = CL_INVALID_OPERATION;
		return NULL;
	}
	if (!fmt || !desc || desc->image_type != CL_MEM_OBJECT_IMAGE2D)
		return real_create(ctx, flags, fmt, desc, host_ptr, err);

	if (fmt->image_channel_order == NV12_PARENT &&
	    (flags & EXT_HOST_PTR) && host_ptr &&
	    ((struct ext_host_ptr *)host_ptr)->alloc_type == ION_HOST_PTR) {
		struct ion_host_ptr *ion = host_ptr;

		pw = align(desc->image_width, 512);
		ph = align(desc->image_height, 512);
		need = pw * ph + pw * align((desc->image_height + 1) / 2, 256);
		size = lseek(ion->fd, 0, SEEK_END);
		lseek(ion->fd, 0, SEEK_SET);
		if (size < 0 || (size_t)size < need ||
		    (pw == desc->image_width && ph == desc->image_height))
			return real_create(ctx, flags, fmt, desc, host_ptr, err);

		d = *desc;
		d.image_width = pw;
		d.image_height = ph;
		mem = real_create(ctx, flags, fmt, &d, host_ptr, err);
		if (mem)
			track_add(mem, pw, ph);
		LOG("NV12 import %zux%zu fd %d size %lld -> %zux%zu (%p)",
		    desc->image_width, desc->image_height, ion->fd,
		    (long long)size, pw, ph, mem);
		return mem;
	}

	if ((fmt->image_channel_order == NV12_Y ||
	     fmt->image_channel_order == NV12_UV) &&
	    track_get(desc->mem_object, &pw, &ph)) {
		d = *desc;
		d.image_width = pw;
		d.image_height = ph;
		return real_create(ctx, flags, fmt, &d, host_ptr, err);
	}

	return real_create(ctx, flags, fmt, desc, host_ptr, err);
}

cl_int clReleaseMemObject(cl_mem mem)
{
	int i;

	pthread_once(&once, init);
	if (!real_release)
		return CL_INVALID_OPERATION;
	/*
	 * Drop the entry only when this is the last reference; children keep
	 * their parent alive, so a stale handle cannot be reused meanwhile.
	 */
	if (mem) {
		cl_uint refs = 0;
		typedef cl_int (*info_t)(cl_mem, cl_mem_info, size_t, void *, size_t *);
		static info_t info;

		if (!info && libcl)
			info = (info_t)dlsym(libcl, "clGetMemObjectInfo");
		if (info && info(mem, CL_MEM_REFERENCE_COUNT, sizeof(refs), &refs, NULL) == CL_SUCCESS &&
		    refs <= 1) {
			pthread_mutex_lock(&lock);
			for (i = 0; i < MAX_TRACK; i++)
				if (track[i].mem == mem)
					track[i].mem = NULL;
			pthread_mutex_unlock(&lock);
		}
	}
	return real_release(mem);
}
