/* Batched Sports prefilter; managed code owns scoring, and the rare text only it can clean up. */
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <limits.h>

#define MAX_TERMS 16384
#define MAX_TERM_CHARS 262144
#define MAX_ROWS 256
#define MAX_CHARS 65536
#define MAX_ROW_CHARS 8192
#define ALPHABET 37
#define DENSE_EDGE_THRESHOLD 4
#define MAX_DENSE_NODES 2048
/* What SportsCatalog.folds says about a character: what it is cleaned up to, and what kind it is. */
#define FOLDS 65536
#define FOLD_TO(f) ((uint16_t)(f))
#define FOLD_LETTER 0x10000
#define FOLD_WORD 0x20000
#define FOLD_SMALL 0x40000
#define FOLD_ASK 0x80000
/* A character of a script written without spaces: a word of its own. */
#define FOLD_ALONE 0x100000
/* A letter or digit that stays one, whatever is around it. */
#define ORDINARY(f) (((f) & (FOLD_WORD | FOLD_SMALL | FOLD_ASK | FOLD_ALONE)) == FOLD_WORD && FOLD_TO(f) >= '0')
/* The longest thing Hebrew or Arabic writes onto the front of a name. Managed matching decides what counts. */
#define LONGEST_PREFIX 3
#define PREFIXED(c) ((c) >= 0x0590 && (c) <= 0x06FF)

typedef struct { int edge, terminal, dense; } Node;
typedef struct { int symbol, target, next; } Edge;
typedef struct Dictionary {
    jlong handle;
    int nodes, edges, capacity, dense_count;
    int refs, removed;
    Node *node;
    Edge *edge;
    int32_t *dense; /* flat dense_count * ALPHABET transition table for high-degree nodes */
    int32_t *wide; /* the root's transitions for other alphabets, or NULL when no term uses one */
    int32_t *fold;
    struct Dictionary *next;
} Dictionary;
typedef struct { int row, title_length, description_length; uint16_t *title, *description; } Result;

static pthread_mutex_t registry_mutex = PTHREAD_MUTEX_INITIALIZER;
static Dictionary *registry;
static uint64_t next_handle = 1;
static jclass g_object_class = NULL;
static jclass g_string_class = NULL;

static void error(JNIEnv *env, const char *type, const char *message) {
    if ((*env)->ExceptionCheck(env)) return;
    jclass cls = (*env)->FindClass(env, type);
    if (cls) { (*env)->ThrowNew(env, cls, message); (*env)->DeleteLocalRef(env, cls); }
}
static void invalid(JNIEnv *env, const char *message) { error(env, "java/lang/IllegalArgumentException", message); }
static void oom(JNIEnv *env) { error(env, "java/lang/OutOfMemoryError", "Bounded native Sports allocation failed"); }
static void destroy_dictionary(Dictionary *d) {
    if (d) { free(d->node); free(d->edge); free(d->dense); free(d->wide); free(d->fold); free(d); }
}
/* Spaces and ASCII are numbered for the dense tables; other alphabets keep their own code. */
static inline int symbol_of(uint16_t c) {
    if (c == ' ') return 0;
    if (c >= 'a' && c <= 'z') return 1 + (int)(c - 'a');
    if (c >= '0' && c <= '9') return 27 + (int)(c - '0');
    return c >= 128 ? (int)c : -1;
}
static inline int edge_target(const Dictionary *d, int node, int key) {
    int dense_idx = d->node[node].dense;
    if (key < 0) return -1;
    if (dense_idx >= 0 && key < ALPHABET) return d->dense[dense_idx * ALPHABET + key];
    if (node == 0 && d->wide && key >= 128) return d->wide[key];
    for (int e = d->node[node].edge; e >= 0; e = d->edge[e].next)
        if (d->edge[e].symbol == key) return d->edge[e].target;
    return -1;
}
static void initialize_node(Node *node) {
    node->edge = -1; node->terminal = 0; node->dense = -1;
}
static Dictionary *lookup_locked(jlong handle) {
    for (Dictionary *d = registry; d; d = d->next)
        if (d->handle == handle) return d;
    return NULL;
}
static void release_dictionary(Dictionary *d) {
    int free_now = 0;
    pthread_mutex_lock(&registry_mutex);
    if (--d->refs == 0 && d->removed) free_now = 1;
    pthread_mutex_unlock(&registry_mutex);
    if (free_now) destroy_dictionary(d);
}
static int ensure_cached_classes(JNIEnv *env) {
    pthread_mutex_lock(&registry_mutex);
    jclass obj = g_object_class;
    jclass str = g_string_class;
    pthread_mutex_unlock(&registry_mutex);
    if (obj && str) return 1;

    jclass local_obj = (*env)->FindClass(env, "java/lang/Object");
    if (!local_obj) return 0;
    jclass local_str = (*env)->FindClass(env, "java/lang/String");
    if (!local_str) { (*env)->DeleteLocalRef(env, local_obj); return 0; }
    jclass global_obj = (jclass)(*env)->NewGlobalRef(env, local_obj);
    jclass global_str = (jclass)(*env)->NewGlobalRef(env, local_str);
    (*env)->DeleteLocalRef(env, local_obj);
    (*env)->DeleteLocalRef(env, local_str);
    if (!global_obj || !global_str) {
        if (global_obj) (*env)->DeleteGlobalRef(env, global_obj);
        if (global_str) (*env)->DeleteGlobalRef(env, global_str);
        return 0;
    }
    pthread_mutex_lock(&registry_mutex);
    if (!g_object_class) g_object_class = global_obj; else (*env)->DeleteGlobalRef(env, global_obj);
    if (!g_string_class) g_string_class = global_str; else (*env)->DeleteGlobalRef(env, global_str);
    pthread_mutex_unlock(&registry_mutex);
    return 1;
}

static int build_wide_root(Dictionary *d) {
    for (int e = d->node[0].edge; e >= 0; e = d->edge[e].next) {
        if (d->edge[e].symbol < 128) continue;
        if (!d->wide) {
            d->wide = (int32_t *)malloc(FOLDS * sizeof(int32_t));
            if (!d->wide) return 0;
            memset(d->wide, 0xFF, FOLDS * sizeof(int32_t));
        }
        d->wide[d->edge[e].symbol] = d->edge[e].target;
    }
    return 1;
}
static int build_dense_tables(Dictionary *d) {
    int count = 0;
    for (int v = 0; v < d->nodes && count < MAX_DENSE_NODES; v++) {
        int deg = 0;
        for (int e = d->node[v].edge; e >= 0; e = d->edge[e].next) deg++;
        if (v == 0 || deg >= DENSE_EDGE_THRESHOLD) {
            d->node[v].dense = count++;
        }
    }
    if (count == 0) return 1;
    d->dense = (int32_t *)malloc((size_t)count * ALPHABET * sizeof(int32_t));
    if (!d->dense) return 0;
    d->dense_count = count;
    for (int i = 0; i < count * ALPHABET; i++) d->dense[i] = -1;
    for (int v = 0; v < d->nodes; v++) {
        int idx = d->node[v].dense;
        if (idx < 0) continue;
        int32_t *row = d->dense + idx * ALPHABET;
        for (int e = d->node[v].edge; e >= 0; e = d->edge[e].next) {
            if (d->edge[e].symbol < ALPHABET) row[d->edge[e].symbol] = d->edge[e].target;
        }
    }
    return 1;
}

JNIEXPORT jlong JNICALL Java_com_nuvio_tv_livetv_sports_SportsTextNative_nativeCreate(JNIEnv *env, jclass cls, jobjectArray terms, jintArray folds) {
    (void)cls;
    if (!terms) { invalid(env, "Terms cannot be null"); return 0; }
    if (!folds || (*env)->GetArrayLength(env, folds) != FOLDS) { invalid(env, "Use one fold for each character"); return 0; }
    jsize count = (*env)->GetArrayLength(env, terms);
    if (count < 1 || count > MAX_TERMS) { invalid(env, "Use 1..16384 normalized terms"); return 0; }
    int total = 0;
    for (jsize i = 0; i < count; i++) {
        jstring term = (jstring)(*env)->GetObjectArrayElement(env, terms, i);
        if (!term) { invalid(env, "Null normalized term"); return 0; }
        jsize n = (*env)->GetStringLength(env, term);
        (*env)->DeleteLocalRef(env, term);
        if (n < 1 || n > MAX_TERM_CHARS - total) { invalid(env, "Normalized dictionary exceeds262144characters"); return 0; }
        total += n;
    }
    Dictionary *d = (Dictionary *)calloc(1, sizeof(*d));
    if (!d) { oom(env); return 0; }
    d->capacity = total + 1;
    d->node = (Node *)malloc((size_t)d->capacity * sizeof(Node));
    d->edge = (Edge *)malloc((size_t)total * sizeof(Edge));
    d->fold = (int32_t *)malloc(FOLDS * sizeof(int32_t));
    if (!d->node || !d->edge || !d->fold) { destroy_dictionary(d); oom(env); return 0; }
    (*env)->GetIntArrayRegion(env, folds, 0, FOLDS, d->fold);
    if ((*env)->ExceptionCheck(env)) { destroy_dictionary(d); return 0; }
    initialize_node(&d->node[0]); d->nodes = 1;
    int copied = 0;
    for (jsize i = 0; i < count; i++) {
        jstring term = (jstring)(*env)->GetObjectArrayElement(env, terms, i);
        if (!term) { destroy_dictionary(d); invalid(env, "Null normalized term"); return 0; }
        jsize n = (*env)->GetStringLength(env, term);
        if (n < 1 || n > total - copied) {
            (*env)->DeleteLocalRef(env, term); destroy_dictionary(d);
            invalid(env, "Dictionary changed beyond its validated character budget"); return 0;
        }
        copied += n;
        const jchar *text = (*env)->GetStringChars(env, term, NULL);
        if (!text) { (*env)->DeleteLocalRef(env, term); destroy_dictionary(d); return 0; }
        int current = 0, valid = 1;
        for (jsize p = 0; p < n; p++) {
            int key = symbol_of(text[p]);
            if (key < 0 || (text[p] == ' ' && (p == 0 || p == n - 1 || text[p - 1] == ' '))) { valid = 0; break; }
            int child = edge_target(d, current, key);
            if (child < 0) {
                if (d->nodes >= d->capacity || d->edges >= total) { valid = 0; break; }
                child = d->nodes++; initialize_node(&d->node[child]);
                Edge *edge = &d->edge[d->edges];
                edge->symbol = key; edge->target = child;
                edge->next = d->node[current].edge; d->node[current].edge = d->edges++;
            }
            current = child;
        }
        (*env)->ReleaseStringChars(env, term, text); (*env)->DeleteLocalRef(env, term);
        if (!valid || d->node[current].terminal) {
            destroy_dictionary(d);
            invalid(env, "Terms must be unique normalized words/phrases"); return 0;
        }
        d->node[current].terminal = 1;
    }
    if (!build_dense_tables(d) || !build_wide_root(d)) { destroy_dictionary(d); oom(env); return 0; }
    pthread_mutex_lock(&registry_mutex);
    int live = 0; for (Dictionary *it = registry; it; it = it->next) live++;
    if (live >= 16 || next_handle > (uint64_t)INT64_MAX) {
        pthread_mutex_unlock(&registry_mutex); destroy_dictionary(d);
        invalid(env, "Too many live native dictionaries"); return 0;
    }
    d->handle = (jlong)next_handle++; d->next = registry; registry = d;
    jlong handle = d->handle;
    pthread_mutex_unlock(&registry_mutex);
    return handle;
}

JNIEXPORT void JNICALL Java_com_nuvio_tv_livetv_sports_SportsTextNative_nativeDestroy(JNIEnv *env, jclass cls, jlong handle) {
    (void)cls;
    if (handle == 0) return;
    int free_now = 0;
    pthread_mutex_lock(&registry_mutex);
    Dictionary **link = &registry;
    while (*link && (*link)->handle != handle) link = &(*link)->next;
    Dictionary *d = *link;
    if (d) {
        *link = d->next;
        d->removed = 1;
        if (d->refs == 0) free_now = 1;
    }
    pthread_mutex_unlock(&registry_mutex);
    if (!d) { invalid(env, "Closed or invalid native dictionary handle"); return; }
    if (free_now) destroy_dictionary(d);
}

/* One cleaned-up text being written. */
typedef struct { uint16_t *out; int n, space, small; } Clean;

/* Adds one character the way SportsCatalog.norm does. Small raised letters are a word of their own. */
static inline void put(Clean *c, int fold) {
    int small = (fold & FOLD_SMALL) != 0;
    if (small != c->small) {
        c->small = small;
        if (!c->space) { c->out[c->n++] = ' '; c->space = 1; }
    }
    uint16_t to = FOLD_TO(fold);
    if (to == 0) return; /* an accent: the letter before it and the one after it stay joined */
    if (fold & FOLD_ALONE) {
        if (!c->space) c->out[c->n++] = ' ';
        c->out[c->n++] = to; c->out[c->n++] = ' ';
        c->space = 1;
    } else if (to == ' ') {
        if (!c->space) { c->out[c->n++] = ' '; c->space = 1; }
    } else if (to == '&') {
        if (!c->space) c->out[c->n++] = ' ';
        c->out[c->n++] = 'a'; c->out[c->n++] = 'n'; c->out[c->n++] = 'd'; c->out[c->n++] = ' ';
        c->space = 1;
    } else { c->out[c->n++] = to; c->space = 0; }
}

/* The same text as SportsCatalog.norm(s), dotted single letters ("N.E.C.") joined first ("nec"),
 * into a caller-provided buffer. Returns its length, or -1 when only the managed code can judge it. */
static inline int normalize(const int32_t *fold, const jchar *input, int length, uint16_t *out) {
    Clean c = { out, 1, 1, 0 };
    out[0] = ' ';
    int before = 0; /* the character before, as it was written */
    for (int i = 0; i < length; i++) {
        int f = fold[input[i]];
        /* Nearly everything is a word of two letters or more: straight through. */
        if (ORDINARY(f) && !c.small && ((before & FOLD_WORD) || (i + 1 < length && (fold[input[i + 1]] & FOLD_WORD)))) {
            int n = c.n;
            do {
                out[n++] = FOLD_TO(f);
                before = f;
                if (++i == length) break;
                f = fold[input[i]];
            } while (ORDINARY(f));
            c.n = n;
            c.space = 0;
            if (i == length) break;
        }
        if (f & FOLD_ASK) return -1;
        if ((f & FOLD_LETTER) && !(before & FOLD_WORD)) {
            int j = i, last = i, count = 0;
            while (j < length && (fold[input[j]] & FOLD_LETTER) && (j + 1 == length || !(fold[input[j + 1]] & FOLD_WORD))) {
                count++; last = j;
                if (j + 2 < length && input[j + 1] == '.' && (fold[input[j + 2]] & FOLD_LETTER)) j += 2; else break;
            }
            if (count >= 2) {
                for (int k = i; k <= last; k += 2) {
                    if (fold[input[k]] & FOLD_ASK) return -1;
                    put(&c, fold[input[k]]);
                }
                i = last;
                before = fold[input[last]];
                continue;
            }
        }
        put(&c, f);
        before = f;
    }
    if (!c.space || c.n == 1) out[c.n++] = ' ';
    return c.n;
}

/* Whether one of the terms is in a cleaned-up text (which begins and ends with a space) as whole words.
 * A term can only begin where a word does, so nothing else is tried, and most words are over after a letter or two. */
static inline int term_at(const Dictionary *d, const uint16_t *text, int length, int p) {
    int node = 0;
    while (p < length) {
        if (text[p] == ' ' && d->node[node].terminal) return 1;
        node = edge_target(d, node, symbol_of(text[p]));
        if (node < 0) break;
        p++;
    }
    return 0;
}

static int scan(const Dictionary *d, const uint16_t *text, int length) {
    int word = 1;
    while (word < length) {
        if (term_at(d, text, length, word)) return 1;
        /* A Hebrew or Arabic name may have a short word written onto it. */
        if (PREFIXED(text[word])) {
            for (int p = word + 1; p <= word + LONGEST_PREFIX && p < length && text[p - 1] != ' '; p++)
                if (text[p] != ' ' && term_at(d, text, length, p)) return 1;
        }
        while (word < length && text[word] != ' ') word++;
        word++;
    }
    return 0;
}

static void free_results(Result *result, int rows) {
    for (int i = 0; i < rows; i++) { free(result[i].title); free(result[i].description); }
}

JNIEXPORT jobjectArray JNICALL Java_com_nuvio_tv_livetv_sports_SportsTextNative_nativeBatch(
    JNIEnv *env, jclass cls, jlong handle, jcharArray packed, jint used, jintArray offsets, jintArray title_lengths,
    jintArray description_lengths, jint rows) {
    (void)cls;
    if (!packed || !offsets || !title_lengths || !description_lengths || rows < 0 || rows > MAX_ROWS || used < 0 || used > MAX_CHARS
        || used > (*env)->GetArrayLength(env, packed) || rows > (*env)->GetArrayLength(env, offsets)
        || rows > (*env)->GetArrayLength(env, title_lengths) || rows > (*env)->GetArrayLength(env, description_lengths)) {
        invalid(env, "Invalid bounded Sports batch dimensions"); return NULL;
    }
    jint start[MAX_ROWS], titles[MAX_ROWS], descriptions[MAX_ROWS];
    (*env)->GetIntArrayRegion(env, offsets, 0, rows, start);
    if ((*env)->ExceptionCheck(env)) return NULL;
    (*env)->GetIntArrayRegion(env, title_lengths, 0, rows, titles);
    if ((*env)->ExceptionCheck(env)) return NULL;
    (*env)->GetIntArrayRegion(env, description_lengths, 0, rows, descriptions);
    if ((*env)->ExceptionCheck(env)) return NULL;
    int max_title = 0, max_desc = 0;
    for (int i = 0; i < rows; i++) {
        if (start[i] < 0 || titles[i] < 0 || descriptions[i] < 0 || titles[i] > MAX_ROW_CHARS - descriptions[i]
            || start[i] > used || titles[i] > used - start[i] || descriptions[i] > used - start[i] - titles[i]) {
            invalid(env, "Out-of-range Sports row slice"); return NULL;
        }
        if (titles[i] > max_title) max_title = titles[i];
        if (descriptions[i] > max_desc) max_desc = descriptions[i];
    }
    jchar *text = (jchar *)malloc((size_t)(used ? used : 1) * sizeof(jchar));
    if (!text) { oom(env); return NULL; }
    (*env)->GetCharArrayRegion(env, packed, 0, used, text);
    if ((*env)->ExceptionCheck(env)) { free(text); return NULL; }

    size_t cap_t = (size_t)max_title * 4 + 2;
    size_t cap_d = (size_t)max_desc * 4 + 2;
    uint16_t *nt_buf = (uint16_t *)malloc(cap_t * sizeof(uint16_t));
    uint16_t *nd_buf = (uint16_t *)malloc(cap_d * sizeof(uint16_t));
    if (!nt_buf || !nd_buf) { free(nt_buf); free(nd_buf); free(text); oom(env); return NULL; }

    /* Hold the mutex only to acquire a refcount; scan lock-free across cores. */
    pthread_mutex_lock(&registry_mutex);
    Dictionary *d = lookup_locked(handle);
    if (!d) {
        pthread_mutex_unlock(&registry_mutex);
        free(nt_buf); free(nd_buf); free(text);
        invalid(env, "Closed or invalid native dictionary handle"); return NULL;
    }
    d->refs++;
    pthread_mutex_unlock(&registry_mutex);

    Result result[MAX_ROWS]; memset(result, 0, sizeof(result));
    int count = 0, failed = 0;
    for (int i = 0; i < rows; i++) {
        int nt_len = normalize(d->fold, text + start[i], titles[i], nt_buf);
        int nd_len = nt_len < 0 ? -1 : normalize(d->fold, text + start[i] + titles[i], descriptions[i], nd_buf);
        if (nd_len < 0) { result[count++].row = i; continue; } /* handed back without its text */
        if (!scan(d, nt_buf, nt_len) && !scan(d, nd_buf, nd_len)) continue;
        uint16_t *nt_copy = (uint16_t *)malloc((size_t)nt_len * sizeof(uint16_t));
        uint16_t *nd_copy = (uint16_t *)malloc((size_t)nd_len * sizeof(uint16_t));
        if (!nt_copy || !nd_copy) { free(nt_copy); free(nd_copy); failed = 1; break; }
        memcpy(nt_copy, nt_buf, (size_t)nt_len * sizeof(uint16_t));
        memcpy(nd_copy, nd_buf, (size_t)nd_len * sizeof(uint16_t));
        Result *r = &result[count++];
        r->row = i; r->title = nt_copy; r->description = nd_copy;
        r->title_length = nt_len; r->description_length = nd_len;
    }
    release_dictionary(d);
    free(nt_buf); free(nd_buf); free(text);
    if (failed) { free_results(result, count); oom(env); return NULL; }
    if (!ensure_cached_classes(env)) { free_results(result, count); return NULL; }

    jobjectArray output = (*env)->NewObjectArray(env, 3, g_object_class, NULL);
    if (!output) { free_results(result, count); return NULL; }
    jintArray ids = (*env)->NewIntArray(env, count);
    if (!ids) { free_results(result, count); return NULL; }
    jobjectArray names = (*env)->NewObjectArray(env, count, g_string_class, NULL);
    if (!names) { free_results(result, count); return NULL; }
    jobjectArray descs = (*env)->NewObjectArray(env, count, g_string_class, NULL);
    if (!descs) { free_results(result, count); return NULL; }

    jint rows_out[MAX_ROWS];
    for (int i = 0; i < count; i++) {
        rows_out[i] = result[i].row;
        if (!result[i].title) continue;
        jstring nt = (*env)->NewString(env, result[i].title, result[i].title_length);
        if (!nt) { free_results(result, count); return NULL; }
        jstring nd = (*env)->NewString(env, result[i].description, result[i].description_length);
        if (!nd) { (*env)->DeleteLocalRef(env, nt); free_results(result, count); return NULL; }
        (*env)->SetObjectArrayElement(env, names, i, nt);
        if ((*env)->ExceptionCheck(env)) { (*env)->DeleteLocalRef(env, nt); (*env)->DeleteLocalRef(env, nd); free_results(result, count); return NULL; }
        (*env)->SetObjectArrayElement(env, descs, i, nd);
        if ((*env)->ExceptionCheck(env)) { (*env)->DeleteLocalRef(env, nt); (*env)->DeleteLocalRef(env, nd); free_results(result, count); return NULL; }
        (*env)->DeleteLocalRef(env, nt); (*env)->DeleteLocalRef(env, nd);
        if ((*env)->ExceptionCheck(env)) { free_results(result, count); return NULL; }
    }
    (*env)->SetIntArrayRegion(env, ids, 0, count, rows_out);
    if ((*env)->ExceptionCheck(env)) { free_results(result, count); return NULL; }
    (*env)->SetObjectArrayElement(env, output, 0, ids);
    if ((*env)->ExceptionCheck(env)) { free_results(result, count); return NULL; }
    (*env)->SetObjectArrayElement(env, output, 1, names);
    if ((*env)->ExceptionCheck(env)) { free_results(result, count); return NULL; }
    (*env)->SetObjectArrayElement(env, output, 2, descs);
    if ((*env)->ExceptionCheck(env)) { free_results(result, count); return NULL; }
    free_results(result, count);
    return (*env)->ExceptionCheck(env) ? NULL : output;
}
