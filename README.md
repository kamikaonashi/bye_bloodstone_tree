# LineageOS 24 device tree for the POCO X5 5G / Redmi Note 12 5G

Codenames: moonstone, sunstone, stone (one build for all, called bloodstone).
Runs on a 7.4 kernel based on android-mainline.

| | |
|---|---|
| SoC | Snapdragon 695 (SM6375) |
| GPU | Adreno 619 |
| Display | 1080 x 2400, 120 Hz |
| Android | 17 |

## Sources

| Repository | Path |
|---|---|
| bye_bloodstone_tree | `device/xiaomi/bloodstone` |
| bye_bloodstone_kernel | `kernel/xiaomi/bloodstone-7.4` |
| bye_bloodstone_vendor | `vendor/xiaomi/bloodstone` |
| bye_hardware_qcom_sm6375_74 | `hardware/qcom-caf/sm6375` |
| LineageOS/android_hardware_xiaomi | `hardware/xiaomi` |

`hardware/qcom-caf/common` and `frameworks/av` need one small patch each, without the second one there is no sound:

```
cd hardware/qcom-caf/common
git am ../sm6375/patches/common/*.patch
cd ../../../frameworks/av
git am ../../hardware/qcom-caf/sm6375/patches/av/*.patch
```

## Building

The ROM uses a prebuilt kernel, so build that first:

```
kernel/xiaomi/bloodstone-7.4/scripts/moonstone/build-prebuilt.sh
```

It ends up in `device/xiaomi/bloodstone-kernel/7.4`. Then build as usual:

```
source build/envsetup.sh
lunch lineage_bloodstone-cp2a-userdebug
m bacon
```

## Extracting the blobs yourself

Only needed if you don't use the vendor repository. Some blobs come from
Motorola devices with the same chip, so there are two steps:

```
./fetch-pinned-blobs.py
./extract-files.py <path to an unpacked sunstone OS2.0.9.0.UMQMIXM dump>
```

## Status

Working: everything.

Known quirk: the CPU cluster stays powered during sleep, because turning it off
resets the phone on battery. Deep sleep and battery life are fine, it's just a
weird quirk and no regression.

## Thanks

- LineageOS
- PixelOS, the kernel for the Motorola tundra helped a lot with porting
- Motorola-Sedona61, for the newer blobs and HALs for this chip
- Everyone in the commit history
