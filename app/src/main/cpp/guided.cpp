// Komiho: Guided Filter 漫画降噪 —— CPU 实现，零外部依赖。
//
// 为什么不是 NLM：Fast NLM 实测 3.1MP 弱档单页 ~11s（真机 log 实锤，
// 算量 = 像素 × 441 搜索偏移 ≈ 79G ops/页，NLM 固有代价），远超实时阅读红线，
// 判定「实时阅读不值得」→ 换 guided filter（He et al., ECCV 2010）。
// Guided filter 的代价与窗口大小无关（box filter 滑动窗口 O(1)/像素），
// 3.1MP 单页 ~100-200ms。
//
// 去噪原理（亮度引导的强度缩放，色相守恒）：
//   1) 只平滑「亮度」：qL = guided_filter(I, guide=预平滑亮度 gI)，保边去颗粒；
//      a = cov(gI,I)/(var(gI)+eps), b = mean(I) − a·mean(gI), qL = a·I + b（重建用原始 I）。
//   2) 保留色相：out_c = p_c · (qL / pL)，三通道同乘一个因子 → R:G:B 比例不变，永不色偏。
// 平坦区 var(gI) << eps → a≈0 → qL≈局部均值 → 因子≈局部均值/原值 → 颗粒被抹掉；
// 线稿/文字区 var(gI) 大 → a≈1 → qL≈I → 因子≈1 → 边缘清晰（保边）。
// ⚠️ 引导图必须先预平滑（GUIDE_SMOOTH_R）：含噪亮度直接当引导时，噪声方差顶高
// var(gI) → 噪区 a 偏大 → 噪声被当「结构」保留（早期开强档也看不出降噪的根因）。
// ⚠️ 为什么不能「逐通道独立 guided filter」（早期版本）：每个通道各自算 a/b，弱档 eps
// 小时通道与亮度相关性差的区块 a 放大甚至变号、各通道窗口常量 meanB 互不相同 → 整体色相
// 漂移（弱档图片变色）；中档 eps 适中时薄笔画边缘被逐通道重建平均掉 → 字体糊。
// 强度缩放法只用亮度算单一因子、色相由同因子守恒，从根上消除这两类失真。
// eps 越大 a 越小、平滑越强（a = var(gI)/(var(gI)+eps)），但过大会软化中等对比细节 ——
// 三档由 Kotlin 侧映射 (radius, eps)：弱 (4, 8) / 中 (8, 24) / 强 (12, 64)，真机实测再调。
// 预平滑后平坦区 var(gI) ≈ σ²/49（7×7 box），σ²≈100 → var(gI)≈2：
//   弱 a≈0.2 / 中 a≈0.08 / 强 a≈0.03，约保留 80%/92%/97% 亮度平滑。
//
// 内存：按 band 处理（band 高 64 行 + r 边界），中间平面只活在一个 band 里，
// 峰值 ~30MB，不随页高增长（对比：全图 float 平面方案要 100MB+）。
// 并行：band 间并行（min(4, cores) 个 worker，各拿各的 band、无锁无线程池）；
// box filter 用可分离滑动窗口 O(1)/像素。
// 失败语义：任何一步失败返回入参 bitmap（Kotlin 回落原图），绝不出黑屏/空图。

#include <jni.h>
#include <android/bitmap.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <thread>
#include <vector>

#define LOG_TAG "GuidedDenoise"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {

inline int clampi(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

// 可分离滑动窗口 box filter（O(1)/像素）。src/dst 均为 W×H float 行紧致平面，
// tmp 为调用方提供的同尺寸工作缓冲。边界按复制（clamp）处理。
void boxBlur(const float *src, float *dst, float *tmp, int W, int H, int r) {
    const int win = 2 * r + 1;
    // 水平：tmp[y][x] = Σ_{v=-r..r} src[y][clamp(x+v)]
    for (int y = 0; y < H; ++y) {
        const float *row = src + static_cast<size_t>(y) * W;
        float *out = tmp + static_cast<size_t>(y) * W;
        float sum = 0.0f;
        for (int k = -r; k <= r; ++k) sum += row[clampi(k, 0, W - 1)];
        for (int x = 0; x < W; ++x) {
            out[x] = sum;
            sum += row[clampi(x + r + 1, 0, W - 1)] - row[clampi(x - r, 0, W - 1)];
        }
    }
    // 垂直：dst[y][x] = tmp 按列滑动窗口 / win²
    const float invArea = 1.0f / (static_cast<float>(win) * static_cast<float>(win));
    for (int x = 0; x < W; ++x) {
        float sum = 0.0f;
        for (int k = -r; k <= r; ++k) sum += tmp[static_cast<size_t>(clampi(k, 0, H - 1)) * W + x];
        for (int y = 0; y < H; ++y) {
            dst[static_cast<size_t>(y) * W + x] = sum * invArea;
            sum += tmp[static_cast<size_t>(clampi(y + r + 1, 0, H - 1)) * W + x] -
                   tmp[static_cast<size_t>(clampi(y - r, 0, H - 1)) * W + x];
        }
    }
}

// 对一个 ext band 跑完整 guided 流程，把输出（按 ext 行存）写进 outR/outG/outB。
// I 为亮度，pR/pG/pB 为原始 RGB（调用方从源位图提取，ext 范围）。
//
// ⚠️ 缓冲管理纪律（早期版本在此崩过）：所有平面在进入循环前**一次性分配**，
// 全函数只用不再归还 —— 空向量 .data() 是 nullptr，boxBlur 直接写 0x0 必 SEGV。
// 约 11 个 ext 平面 × ~0.72MB（64+2r 行 × 2048 宽）≈ 8MB/worker，可接受。
void guidedBand(const float *I, const float *pR, const float *pG, const float *pB, int W, int Hb,
                int r, float eps, float *outR, float *outG, float *outB) {
    constexpr int GUIDE_SMOOTH_R = 3;
    const size_t plane = static_cast<size_t>(W) * Hb;
    auto mk = [&]() { return std::vector<float>(plane); };
    std::vector<float> work = mk();   // boxBlur 的可分离工作缓冲
    std::vector<float> gI = mk(), meanI = mk(), sq = mk(), varI = mk();
    std::vector<float> meanP = mk(), IP = mk(), corrIP = mk();
    std::vector<float> a = mk(), b = mk(), meanA = mk(), meanB = mk();
    std::vector<float> qL = mk();     // 平滑后的亮度

    // 引导图 = 预平滑亮度（固定小半径，与档位 radius 无关）。
    boxBlur(I, gI.data(), work.data(), W, Hb, GUIDE_SMOOTH_R);

    // 引导统计：mean_gI、分母 var_gI + eps = box(gI²) − mean_gI² + eps
    boxBlur(gI.data(), meanI.data(), work.data(), W, Hb, r);
    for (size_t i = 0; i < plane; ++i) sq[i] = gI[i] * gI[i];
    boxBlur(sq.data(), varI.data(), work.data(), W, Hb, r);
    for (size_t i = 0; i < plane; ++i) {
        const float mi = meanI[i];
        varI[i] = varI[i] - mi * mi + eps;
    }

    // 信号 = 亮度 I；统计用引导 gI。
    boxBlur(I, meanP.data(), work.data(), W, Hb, r);
    for (size_t i = 0; i < plane; ++i) IP[i] = gI[i] * I[i];
    boxBlur(IP.data(), corrIP.data(), work.data(), W, Hb, r);
    for (size_t i = 0; i < plane; ++i) {
        const float cov = corrIP[i] - meanI[i] * meanP[i];
        a[i] = cov / varI[i];
        b[i] = meanP[i] - a[i] * meanI[i];
    }
    boxBlur(a.data(), meanA.data(), work.data(), W, Hb, r);
    boxBlur(b.data(), meanB.data(), work.data(), W, Hb, r);
    // 重建用原始亮度 I（保边）：qL 是平滑后的亮度。
    for (size_t i = 0; i < plane; ++i) {
        qL[i] = meanA[i] * I[i] + meanB[i];
    }

    // 强度缩放：三通道同乘 factor = qL / max(I,1)，色相（R:G:B 比）严格守恒。
    const float *srcCh[3] = {pR, pG, pB};
    float *dstCh[3] = {outR, outG, outB};
    for (int c = 0; c < 3; ++c) {
        for (size_t i = 0; i < plane; ++i) {
            const float denom = I[i] > 1.0f ? I[i] : 1.0f;
            dstCh[c][i] = srcCh[c][i] * (qL[i] / denom);
        }
    }
}

}  // namespace

extern "C" JNIEXPORT jobject JNICALL
Java_eu_kanade_tachiyomi_util_MihonSyEnhancer_nativeGuidedDenoise(JNIEnv *env, jobject thiz,
                                                                  jobject bitmap, jfloat eps,
                                                                  jint radius) {
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        LOGE("AndroidBitmap_getInfo failed");
        return bitmap;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        LOGE("Unsupported bitmap format %d", info.format);
        return bitmap;
    }
    const int W = static_cast<int>(info.width);
    const int H = static_cast<int>(info.height);
    const int r = std::max(1, radius);
    if (W <= 0 || H <= 0) return bitmap;

    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        LOGE("Failed to lock input pixels");
        return bitmap;
    }
    const uint8_t *src = static_cast<const uint8_t *>(pixels);
    const size_t srcStride = info.stride;

    const auto start = std::chrono::steady_clock::now();

    // 输出位图（与 lanczos3.cpp 同款 JNI 流程）。
    jclass bitmapClass = env->FindClass("android/graphics/Bitmap");
    if (!bitmapClass) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return bitmap;
    }
    jmethodID createBitmapMethod = env->GetStaticMethodID(
        bitmapClass, "createBitmap", "(IILandroid/graphics/Bitmap$Config;)Landroid/graphics/Bitmap;");
    jclass configClass = env->FindClass("android/graphics/Bitmap$Config");
    if (!createBitmapMethod || !configClass) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return bitmap;
    }
    jfieldID configField =
        env->GetStaticFieldID(configClass, "ARGB_8888", "Landroid/graphics/Bitmap$Config;");
    if (!configField) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return bitmap;
    }
    jobject config = env->GetStaticObjectField(configClass, configField);
    jobject outBitmap = env->CallStaticObjectMethod(bitmapClass, createBitmapMethod, W, H, config);
    if (env->ExceptionCheck() || !outBitmap) {
        env->ExceptionClear();
        AndroidBitmap_unlockPixels(env, bitmap);
        LOGE("Failed to create output bitmap");
        return bitmap;
    }
    void *outPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, outBitmap, &outPixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, bitmap);
        LOGE("Failed to lock output pixels");
        return bitmap;
    }
    uint8_t *dst = static_cast<uint8_t *>(outPixels);
    AndroidBitmapInfo outInfo;
    if (AndroidBitmap_getInfo(env, outBitmap, &outInfo) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, bitmap);
        AndroidBitmap_unlockPixels(env, outBitmap);
        LOGE("Failed to get output bitmap info");
        return bitmap;
    }
    const size_t dstStride = outInfo.stride;

    // band 划分：band 高 64 行，上下各留 r 行边界（box 支撑半径），边界 clamp 到整图。
    const int bandH = 64;
    int nWorkers = static_cast<int>(std::thread::hardware_concurrency());
    if (nWorkers <= 0) nWorkers = 1;
    nWorkers = std::min(nWorkers, 4);
    const int nBands = (H + bandH - 1) / bandH;
    nWorkers = std::min(nWorkers, nBands);

    // band 间并行：每个 worker 独立取 band，互不共享中间缓冲。
    std::atomic<int> nextBand{0};
    auto worker = [&]() {
        for (;;) {
            const int band = nextBand.fetch_add(1);
            if (band >= nBands) return;
            const int y0 = band * bandH;
            const int y1 = std::min(y0 + bandH, H);
            const int n = y1 - y0;
            const int e0 = clampi(y0 - r, 0, H - 1);  // ext 起点（clamp 后可能不足 2r，够了）
            const int e1 = clampi(y1 + r - 1, 0, H - 1);
            const int Hb = e1 - e0 + 1;
            const int off = y0 - e0;  // band 首行在 ext 中的偏移

            // 提取 ext band：I（亮度）+ R/G/B（float 0..255），行紧致。
            std::vector<float> I(static_cast<size_t>(W) * Hb), pR(I.size()), pG(I.size()), pB(I.size());
            for (int y = 0; y < Hb; ++y) {
                const uint8_t *row =
                    src + static_cast<size_t>(clampi(e0 + y, 0, H - 1)) * srcStride;
                float *iRow = &I[static_cast<size_t>(y) * W];
                float *rRow = &pR[static_cast<size_t>(y) * W];
                float *gRow = &pG[static_cast<size_t>(y) * W];
                float *bRow = &pB[static_cast<size_t>(y) * W];
                for (int x = 0; x < W; ++x) {
                    const int ri = row[x * 4 + 0], gi = row[x * 4 + 1], bi = row[x * 4 + 2];
                    iRow[x] = 0.299f * ri + 0.587f * gi + 0.114f * bi;
                    rRow[x] = static_cast<float>(ri);
                    gRow[x] = static_cast<float>(gi);
                    bRow[x] = static_cast<float>(bi);
                }
            }

            std::vector<float> qR(I.size()), qG(I.size()), qB(I.size());
            guidedBand(I.data(), pR.data(), pG.data(), pB.data(), W, Hb, r, eps, qR.data(),
                       qG.data(), qB.data());

            // 写回 band 行（不含 ext 边界），alpha 从源行拷贝。
            for (int y = 0; y < n; ++y) {
                const int srcY = clampi(y0 + y, 0, H - 1);
                const uint8_t *srow = src + static_cast<size_t>(srcY) * srcStride;
                uint8_t *drow = dst + static_cast<size_t>(srcY) * dstStride;
                const size_t extBase = static_cast<size_t>(off + y) * W;
                for (int x = 0; x < W; ++x) {
                    drow[x * 4 + 0] = static_cast<uint8_t>(clampi(static_cast<int>(qR[extBase + x] + 0.5f), 0, 255));
                    drow[x * 4 + 1] = static_cast<uint8_t>(clampi(static_cast<int>(qG[extBase + x] + 0.5f), 0, 255));
                    drow[x * 4 + 2] = static_cast<uint8_t>(clampi(static_cast<int>(qB[extBase + x] + 0.5f), 0, 255));
                    drow[x * 4 + 3] = srow[x * 4 + 3];
                }
            }
        }
    };
    std::vector<std::thread> threads;
    for (int i = 1; i < nWorkers; ++i) threads.emplace_back(worker);
    worker();
    for (auto &th : threads) th.join();

    AndroidBitmap_unlockPixels(env, bitmap);
    AndroidBitmap_unlockPixels(env, outBitmap);

    const auto ms =
        std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now() - start)
            .count();
    LOGI("denoised %dx%d r=%d eps=%.0f workers=%d in %lldms", W, H, r, eps, nWorkers,
         static_cast<long long>(ms));
    return outBitmap;
}

// ============================================================================
// Komiho (1.9.20): AI 去网点（保线稿）—— nativeDescreen
//
// 背景: 原稿自带网点纸；AI 2x 把网点锐化成 2~6px 的硬点阵，显示缩小后与屏幕像素
// 栅格拍频出摩尔纹/网点感。1.9.18/1.9.19 两版用「低通 + 连续掩膜」的思路，线上在
// 真机实测的教训是: 掩膜响应带宽≈低通宽度 → 线两侧留一圈网点；软掩膜把线稿半糊；
// 低通没排除墨线 → 线旁发灰。整页看起来就是「一团糊 + 网点条纹」。
// 1.9.20 改为「按结构分类的硬处理」（全在亮度域做，RGB 同加 delta 保色相）:
//   1) T0 = 3 次 box(r) 低通（σ≈r，r≈W/320×档位）→ 网点被积成均匀灰;
//   2) 强墨图: |Y - T0| > 55 的像素; 4 连通域分解 → 连通域即「结构/点」:
//      - 线稿/文字/黑块: 面积 >= 14 或 外接框最长边 >= 5 的连通域; 大域再用二阶矩
//        各向异性 + 填充率剔除「网点连成的稀疏网」(暗部: 各向同性且填充率低 → 点阵网);
//        亮部只保留细长线 (高光/反白线) 与紧凑中大型亮块(眼睛高光等)，把白纸/白隙网踢掉;
//      - 其余小连通域 (单颗网点) 不保护。
//   3) 保护域向外 2px 约束膨胀 (只吃 |Y-T0|>8 的 AA 边) → 线稿边缘保留原像素;
//   4) 网点区域门控 H: 未被保护的弱墨像素 (|Y-T0|>24) 做局部密度 (单次 box, 半径 max(2,r/2))
//      > 2% 才算网点区 —— 白底、平涂、渐变、照片区完全不动 (不被模糊);
//   5) 平滑色调 T1 = 排除保护域后的归一化低通 (墨线不向周围渗灰) + 保护域周围 band=2r+2
//      由外向内扩散回填 (消除线旁跨线混色/灰边) → T2;
//   6) 输出: 保护像素逐字节拷贝原图；H 区像素 RGB 同加 (T2 - Y)；其余像素原样拷贝。
// 这样线稿像素永不被模糊/半糊，非网点区完全不动，网点区变成均匀灰。
// 内存: 条带分块（每条约 2.5MP，20 B/px → 峰值约 50MB），任意尺寸（含 32MP 条漫）都生效。
// 任何失败返回入参 bitmap（Kotlin 侧回落原图），绝不出黑屏/空图。
// ============================================================================
namespace {

struct DescreenParams {
    int r;     // 主低通 box 半径（3 次 → σ≈r）
    int band;  // 线稿周围扩散回填带宽
};

DescreenParams descreenParams(int level, int W) {
    const float scale = level <= 1 ? 0.85f : (level == 2 ? 1.0f : 1.25f);
    int r = static_cast<int>(std::lround((static_cast<double>(W) / 320.0) * scale));
    r = clampi(r, 3, 12);
    return {r, 2 * r + 2};
}

// 原地单次可分离 box filter（边界 clamp）。行/列临时缓冲仅 O(max(W,H))。
void dsBoxPass(float *buf, int W, int H, int r, std::vector<float> &line) {
    const int win = 2 * r + 1;
    const float inv = 1.0f / (static_cast<float>(win) * static_cast<float>(win));
    for (int y = 0; y < H; ++y) {
        float *row = buf + static_cast<size_t>(y) * W;
        float s = 0.0f;
        for (int k = -r; k <= r; ++k) s += row[clampi(k, 0, W - 1)];
        for (int x = 0; x < W; ++x) {
            line[x] = s;
            s += row[clampi(x + r + 1, 0, W - 1)] - row[clampi(x - r, 0, W - 1)];
        }
        for (int x = 0; x < W; ++x) row[x] = line[x];
    }
    for (int x = 0; x < W; ++x) {
        float s = 0.0f;
        for (int k = -r; k <= r; ++k) s += buf[static_cast<size_t>(clampi(k, 0, H - 1)) * W + x];
        for (int y = 0; y < H; ++y) {
            line[y] = s * inv;
            s += buf[static_cast<size_t>(clampi(y + r + 1, 0, H - 1)) * W + x] -
                 buf[static_cast<size_t>(clampi(y - r, 0, H - 1)) * W + x];
        }
        for (int y = 0; y < H; ++y) buf[static_cast<size_t>(y) * W + x] = line[y];
    }
}

// 原地 3 次 box(r) 低通（σ≈r）。
void dsBlur3(float *buf, int W, int H, int r) {
    std::vector<float> line(static_cast<size_t>(W > H ? W : H));
    for (int p = 0; p < 3; ++p) dsBoxPass(buf, W, H, r, line);
}

// 4 连通域分解 + 结构分类；线稿/文字/黑块写入 protect，单颗网点不写。
// bright=false 暗部（黑墨）；bright=true 亮部（白隙/高光）。
void dsClassify(const uint8_t *ink, int W, int H, bool bright, uint8_t *protect, uint8_t *vis,
                std::vector<int> &comp) {
    const size_t N = static_cast<size_t>(W) * H;
    std::memset(vis, 0, N);
    for (int sy = 0; sy < H; ++sy) {
        for (int sx = 0; sx < W; ++sx) {
            const int sp = sy * W + sx;
            if (!ink[sp] || vis[sp]) continue;
            comp.clear();
            comp.push_back(sp);
            vis[sp] = 1;
            int minx = sx;
            int maxx = sx;
            int miny = sy;
            int maxy = sy;
            double sxm = 0.0;
            double sym = 0.0;
            for (size_t qi = 0; qi < comp.size(); ++qi) {
                const int p = comp[qi];
                const int py = p / W;
                const int px = p - py * W;
                sxm += static_cast<double>(px);
                sym += static_cast<double>(py);
                if (px < minx) minx = px;
                if (px > maxx) maxx = px;
                if (py < miny) miny = py;
                if (py > maxy) maxy = py;
                if (px > 0) {
                    const int q = p - 1;
                    if (ink[q] && !vis[q]) {
                        vis[q] = 1;
                        comp.push_back(q);
                    }
                }
                if (px + 1 < W) {
                    const int q = p + 1;
                    if (ink[q] && !vis[q]) {
                        vis[q] = 1;
                        comp.push_back(q);
                    }
                }
                if (py > 0) {
                    const int q = p - W;
                    if (ink[q] && !vis[q]) {
                        vis[q] = 1;
                        comp.push_back(q);
                    }
                }
                if (py + 1 < H) {
                    const int q = p + W;
                    if (ink[q] && !vis[q]) {
                        vis[q] = 1;
                        comp.push_back(q);
                    }
                }
            }
            const int area = static_cast<int>(comp.size());
            const int bw = maxx - minx + 1;
            const int bh = maxy - miny + 1;
            bool good = (area >= 14) || (std::max(bw, bh) >= 5);
            if (good && area > 40) {
                const double mx = sxm / area;
                const double my = sym / area;
                double vx = 0.0;
                double vy = 0.0;
                double cxy = 0.0;
                for (int p : comp) {
                    const double px = static_cast<double>(p % W);
                    const double py = static_cast<double>(p / W);
                    const double dx = px - mx;
                    const double dy = py - my;
                    vx += dx * dx;
                    vy += dy * dy;
                    cxy += dx * dy;
                }
                vx /= area;
                vy /= area;
                cxy /= area;
                const double tr = vx + vy;
                double disc = tr * tr / 4.0 - (vx * vy - cxy * cxy);
                if (disc < 0.0) disc = 0.0;
                disc = std::sqrt(disc);
                const double l1 = tr / 2.0 + disc;
                const double l2 = tr / 2.0 - disc;
                const double aniso = (l1 - l2) / (tr + 1e-6);
                const double fill = static_cast<double>(area) / static_cast<double>(bw * bh);
                if (!bright) {
                    if (aniso < 0.5 && fill < 0.4) good = false;
                } else {
                    const bool thin = (fill < 0.5 && aniso > 0.55);
                    const bool blob = (area >= 30 && area <= 600 && fill >= 0.6 &&
                                       std::max(bw, bh) <= 40);
                    if (!(thin || blob)) good = false;
                }
            }
            if (good) {
                for (int p : comp) protect[p] = 1;
            }
        }
    }
}

// 约束 8 邻域膨胀 iters 次：只允许进入 allow 为 1 的像素。返回最终缓冲指针。
uint8_t *dsDilateConstrained(uint8_t *prot, uint8_t *alt, const uint8_t *allow, int W, int H,
                             int iters) {
    const size_t N = static_cast<size_t>(W) * H;
    for (int it = 0; it < iters; ++it) {
        std::memcpy(alt, prot, N);
        bool changed = false;
        for (int y = 0; y < H; ++y) {
            for (int x = 0; x < W; ++x) {
                const size_t p = static_cast<size_t>(y) * W + x;
                if (prot[p] || !allow[p]) continue;
                bool ok = false;
                for (int dy = -1; dy <= 1 && !ok; ++dy) {
                    const int ny = y + dy;
                    if (ny < 0 || ny >= H) continue;
                    for (int dx = -1; dx <= 1; ++dx) {
                        if (dx == 0 && dy == 0) continue;
                        const int nx = x + dx;
                        if (nx < 0 || nx >= W) continue;
                        if (prot[static_cast<size_t>(ny) * W + nx]) {
                            ok = true;
                            break;
                        }
                    }
                }
                if (ok) {
                    alt[p] = 1;
                    changed = true;
                }
            }
        }
        uint8_t *t = prot;
        prot = alt;
        alt = t;
        if (!changed) break;
    }
    return prot;
}

// 二值图 chamfer(3-4) 距离变换（距最近 mask 像素），上限 cap+2。
void dsChamfer(const uint8_t *M, float *dist, int W, int H, float cap) {
    const size_t n = static_cast<size_t>(W) * H;
    const float inf = cap + 2.0f;
    for (size_t i = 0; i < n; ++i) dist[i] = M[i] ? 0.0f : inf;
    const float a = 1.0f;
    const float b = 1.414214f;
    for (int y = 0; y < H; ++y) {
        for (int x = 0; x < W; ++x) {
            const size_t p = static_cast<size_t>(y) * W + x;
            float v = dist[p];
            if (v == 0.0f) continue;
            if (x > 0) {
                const float c = dist[p - 1] + a;
                if (c < v) v = c;
            }
            if (y > 0) {
                float c = dist[p - W] + a;
                if (c < v) v = c;
                if (x > 0) {
                    c = dist[p - W - 1] + b;
                    if (c < v) v = c;
                }
                if (x < W - 1) {
                    c = dist[p - W + 1] + b;
                    if (c < v) v = c;
                }
            }
            dist[p] = v < inf ? v : inf;
        }
    }
    for (int y = H - 1; y >= 0; --y) {
        for (int x = W - 1; x >= 0; --x) {
            const size_t p = static_cast<size_t>(y) * W + x;
            float v = dist[p];
            if (v == 0.0f) continue;
            if (x < W - 1) {
                const float c = dist[p + 1] + a;
                if (c < v) v = c;
            }
            if (y < H - 1) {
                float c = dist[p + W] + a;
                if (c < v) v = c;
                if (x < W - 1) {
                    c = dist[p + W + 1] + b;
                    if (c < v) v = c;
                }
                if (x > 0) {
                    c = dist[p + W - 1] + b;
                    if (c < v) v = c;
                }
            }
            dist[p] = v < inf ? v : inf;
        }
    }
}

// 把 T 中距掩膜 ≤ band 的像素用「从带外向内」逐圈扩散的值覆盖（T 原地更新）。
// 目的: 低通估色调时线两侧会跨线混色（白底/灰网点交界出现灰边），带内用本侧外推值替代。
void dsFillBand(float *T, const float *dist, uint8_t *state, int W, int H, int band) {
    const size_t n = static_cast<size_t>(W) * H;
    for (size_t i = 0; i < n; ++i) state[i] = dist[i] > static_cast<float>(band) ? 1 : 0;
    std::vector<size_t> upIdx;
    std::vector<float> upVal;
    upIdx.reserve(n / 8 + 64);
    upVal.reserve(n / 8 + 64);
    for (int it = 0; it < band; ++it) {
        upIdx.clear();
        upVal.clear();
        for (int y = 0; y < H; ++y) {
            const size_t row = static_cast<size_t>(y) * W;
            const size_t rowU = static_cast<size_t>(y > 0 ? y - 1 : 0) * W;
            const size_t rowD = static_cast<size_t>(y + 1 < H ? y + 1 : H - 1) * W;
            for (int x = 0; x < W; ++x) {
                const size_t p = row + x;
                if (state[p]) continue;
                const int xm = x > 0 ? x - 1 : 0;
                const int xp = x + 1 < W ? x + 1 : W - 1;
                float s = 0.0f;
                int c = 0;
                size_t q = rowU + xm;
                if (state[q]) { s += T[q]; ++c; }
                q = rowU + x;
                if (state[q]) { s += T[q]; ++c; }
                q = rowU + xp;
                if (state[q]) { s += T[q]; ++c; }
                q = row + xm;
                if (state[q]) { s += T[q]; ++c; }
                q = row + xp;
                if (state[q]) { s += T[q]; ++c; }
                q = rowD + xm;
                if (state[q]) { s += T[q]; ++c; }
                q = rowD + x;
                if (state[q]) { s += T[q]; ++c; }
                q = rowD + xp;
                if (state[q]) { s += T[q]; ++c; }
                if (c > 0) {
                    upIdx.push_back(p);
                    upVal.push_back(s / static_cast<float>(c));
                }
            }
        }
        if (upIdx.empty()) break;
        for (size_t k = 0; k < upIdx.size(); ++k) {
            T[upIdx[k]] = upVal[k];
            state[upIdx[k]] = 1;
        }
    }
}


// 单条带（上下已含 pad 余量 y0..y1）跑完整条去网点流水线，只写出 [outY0, outY1) 行。
// 目的: 支持大图（条漫 AI 2x 可达 32MP）—— 整幅 float 平面要 20B/px，按条带切分后
// 峰值内存固定 ≈ 20B × W × (stripe + 2*pad)。pad 覆盖 3 次 box 低通的传播(3r) +
// 保护域扩张与回填带宽(band)，条带中心的输出与整幅处理一致。
void dsProcessStripe(const uint8_t *src, size_t srcStride, int W, int y0, int y1,
                     uint8_t *dst, size_t dstStride, int outY0, int outY1,
                     const DescreenParams &P) {
    const int Hb = y1 - y0;
    const size_t N = static_cast<size_t>(W) * static_cast<size_t>(Hb);
    std::vector<float> Y(N), T(N), S1(N), S2(N);
    std::vector<uint8_t> bProtect(N, 0), bA(N), bB(N), bH(N);
    std::vector<int> comp;
    comp.reserve(4096);

    for (int y = 0; y < Hb; ++y) {
        const uint8_t *row = src + static_cast<size_t>(y0 + y) * srcStride;
        float *yr = Y.data() + static_cast<size_t>(y) * W;
        for (int x = 0; x < W; ++x) {
            yr[x] = 0.299f * row[x * 4 + 0] + 0.587f * row[x * 4 + 1] +
                    0.114f * row[x * 4 + 2];
        }
    }

    // 1) 初始低通色调 T0。
    std::memcpy(T.data(), Y.data(), N * sizeof(float));
    dsBlur3(T.data(), W, Hb, P.r);

    // 2) 强墨连通域分类：线稿/文字/黑块 → bProtect。
    const float kStrong = 55.0f;
    for (int pol = 0; pol < 2; ++pol) {
        if (pol == 0) {
            for (size_t i = 0; i < N; ++i) bA[i] = (T[i] - Y[i]) > kStrong ? 1 : 0;
        } else {
            for (size_t i = 0; i < N; ++i) bA[i] = (Y[i] - T[i]) > kStrong ? 1 : 0;
        }
        dsClassify(bA.data(), W, Hb, pol == 1, bProtect.data(), bB.data(), comp);
    }

    // 3) 保护域向外 2px 约束膨胀（只吃 AA 边像素）。
    for (size_t i = 0; i < N; ++i) {
        bA[i] = std::fabs(Y[i] - T[i]) > 8.0f ? 1 : 0;
    }
    uint8_t *protPtr = dsDilateConstrained(bProtect.data(), bB.data(), bA.data(), W, Hb, 2);
    if (protPtr != bProtect.data()) std::memcpy(bProtect.data(), protPtr, N);
    const uint8_t *protect = bProtect.data();

    // 4) 网点区域门控 H：未保护的弱墨像素局部密度 > 2%。
    const float kWeak = 24.0f;
    for (size_t i = 0; i < N; ++i) {
        S1[i] = (!protect[i] && std::fabs(Y[i] - T[i]) > kWeak) ? 1.0f : 0.0f;
    }
    {
        std::vector<float> line(static_cast<size_t>(W > Hb ? W : Hb));
        dsBoxPass(S1.data(), W, Hb, std::max(2, P.r / 2), line);
    }
    for (size_t i = 0; i < N; ++i) bH[i] = S1[i] > 0.02f ? 1 : 0;

    // 5) 排除保护域（1px 扩张）后的归一化低通 T1。
    for (int y = 0; y < Hb; ++y) {
        for (int x = 0; x < W; ++x) {
            const size_t p = static_cast<size_t>(y) * W + x;
            bool near = false;
            for (int dy = -1; dy <= 1 && !near; ++dy) {
                const int ny = y + dy;
                if (ny < 0 || ny >= Hb) continue;
                for (int dx = -1; dx <= 1; ++dx) {
                    const int nx = x + dx;
                    if (nx < 0 || nx >= W) continue;
                    if (protect[static_cast<size_t>(ny) * W + nx]) {
                        near = true;
                        break;
                    }
                }
            }
            const float w = near ? 0.0f : 1.0f;
            S1[p] = Y[p] * w;
            S2[p] = w;
        }
    }
    dsBlur3(S1.data(), W, Hb, P.r);
    dsBlur3(S2.data(), W, Hb, P.r);
    for (size_t i = 0; i < N; ++i) {
        const float den = S2[i];
        T[i] = den > 0.05f ? S1[i] / den : T[i];
    }

    // 6) 保护域周围 band 内用本侧外推值回填（消除跨线混色与灰边）。
    dsChamfer(protect, S1.data(), W, Hb, static_cast<float>(P.band));
    dsFillBand(T.data(), S1.data(), bA.data(), W, Hb, P.band);

    // 7) 输出: 保护像素/非网点区逐字节拷贝原图；网点区 RGB 同加 delta 保色相。
    for (int y = outY0; y < outY1; ++y) {
        const int ly = y - y0;
        const uint8_t *sRow = src + static_cast<size_t>(y) * srcStride;
        uint8_t *dRow = dst + static_cast<size_t>(y) * dstStride;
        const size_t base = static_cast<size_t>(ly) * W;
        for (int x = 0; x < W; ++x) {
            const size_t i = base + x;
            if (protect[i] || !bH[i]) {
                dRow[x * 4 + 0] = sRow[x * 4 + 0];
                dRow[x * 4 + 1] = sRow[x * 4 + 1];
                dRow[x * 4 + 2] = sRow[x * 4 + 2];
                dRow[x * 4 + 3] = sRow[x * 4 + 3];
            } else {
                const float yv = 0.299f * sRow[x * 4 + 0] + 0.587f * sRow[x * 4 + 1] +
                                 0.114f * sRow[x * 4 + 2];
                const float delta = T[i] - yv;
                for (int c = 0; c < 3; ++c) {
                    const int v =
                        static_cast<int>(static_cast<float>(sRow[x * 4 + c]) + delta + 0.5f);
                    dRow[x * 4 + c] = static_cast<uint8_t>(clampi(v, 0, 255));
                }
                dRow[x * 4 + 3] = sRow[x * 4 + 3];
            }
        }
    }
}

}  // namespace

extern "C" JNIEXPORT jobject JNICALL
Java_eu_kanade_tachiyomi_util_MihonSyEnhancer_nativeDescreen(JNIEnv *env, jobject thiz,
                                                             jobject bitmap, jint level) {
    if (level <= 0) return bitmap;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
        LOGE("descreen: AndroidBitmap_getInfo failed");
        return bitmap;
    }
    if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        LOGE("descreen: unsupported bitmap format %d", info.format);
        return bitmap;
    }
    const int W = static_cast<int>(info.width);
    const int H = static_cast<int>(info.height);
    if (W < 64 || H < 64) return bitmap;
    void *pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        LOGE("descreen: lock input failed");
        return bitmap;
    }
    const uint8_t *src = static_cast<const uint8_t *>(pixels);
    const size_t srcStride = info.stride;

    const auto start = std::chrono::steady_clock::now();

    // 输出位图（与 nativeGuidedDenoise 同款 JNI 流程）。
    jclass bitmapClass = env->FindClass("android/graphics/Bitmap");
    if (!bitmapClass) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return bitmap;
    }
    jmethodID createBitmapMethod = env->GetStaticMethodID(
        bitmapClass, "createBitmap", "(IILandroid/graphics/Bitmap$Config;)Landroid/graphics/Bitmap;");
    jclass configClass = env->FindClass("android/graphics/Bitmap$Config");
    if (!createBitmapMethod || !configClass) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return bitmap;
    }
    jfieldID configField =
        env->GetStaticFieldID(configClass, "ARGB_8888", "Landroid/graphics/Bitmap$Config;");
    if (!configField) {
        AndroidBitmap_unlockPixels(env, bitmap);
        return bitmap;
    }
    jobject config = env->GetStaticObjectField(configClass, configField);
    jobject outBitmap = env->CallStaticObjectMethod(bitmapClass, createBitmapMethod, W, H, config);
    if (env->ExceptionCheck() || !outBitmap) {
        env->ExceptionClear();
        AndroidBitmap_unlockPixels(env, bitmap);
        LOGE("descreen: create output bitmap failed");
        return bitmap;
    }
    void *outPixels = nullptr;
    if (AndroidBitmap_lockPixels(env, outBitmap, &outPixels) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, bitmap);
        LOGE("descreen: lock output failed");
        return bitmap;
    }
    uint8_t *dst = static_cast<uint8_t *>(outPixels);
    AndroidBitmapInfo outInfo;
    if (AndroidBitmap_getInfo(env, outBitmap, &outInfo) != ANDROID_BITMAP_RESULT_SUCCESS) {
        AndroidBitmap_unlockPixels(env, bitmap);
        AndroidBitmap_unlockPixels(env, outBitmap);
        return bitmap;
    }
    const size_t dstStride = outInfo.stride;

    const DescreenParams P = descreenParams(level, W);

    // 条带大小: 目标每条约 2.5MP（峰值内存约 50MB）；pad 覆盖 3 次 box 低通(3r) +
    // 保护域回填带宽(band) + 余量。旧版 8MP 整幅门槛会把条漫 2x(常见 10~32MP)整页跳过，
    // 导致「打开去网点完全没效果」，故改为分块后不再限制总尺寸。
    const int pad = 5 * P.r + 12;
    int stripe = static_cast<int>(2500000 / (W > 0 ? W : 1));
    if (stripe < 128) stripe = 128;
    if (stripe > 1024) stripe = 1024;
    for (int by0 = 0; by0 < H; by0 += stripe) {
        const int by1 = std::min(H, by0 + stripe);
        const int y0 = std::max(0, by0 - pad);
        const int y1 = std::min(H, by1 + pad);
        dsProcessStripe(src, srcStride, W, y0, y1, dst, dstStride, by0, by1, P);
    }

    AndroidBitmap_unlockPixels(env, bitmap);
    AndroidBitmap_unlockPixels(env, outBitmap);
    const auto ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                        std::chrono::steady_clock::now() - start)
                        .count();
    LOGI("descreen v4 level=%d %dx%d r=%d band=%d stripe=%d %lldms", static_cast<int>(level), W, H,
         P.r, P.band, stripe, static_cast<long long>(ms));
    return outBitmap;
}
