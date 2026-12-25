#=============================================================================
# Copyright (c) 2021 Qualcomm Technologies, Inc.
# All Rights Reserved.
# Confidential and Proprietary - Qualcomm Technologies, Inc.
#
# Copyright (c) 2012-2013, 2016-2020, The Linux Foundation. All rights reserved.
#
# Redistribution and use in source and binary forms, with or without
# modification, are permitted provided that the following conditions are
# met:
#     * Redistributions of source code must retain the above copyright
#       notice, this list of conditions and the following disclaimer.
#     * Redistributions in binary form must reproduce the above
#       copyright notice, this list of conditions and the following
#       disclaimer in the documentation and/or other materials provided
#       with the distribution.
#     * Neither the name of The Linux Foundation nor the names of its
#       contributors may be used to endorse or promote products derived
#       from this software without specific prior written permission.
#
# THIS SOFTWARE IS PROVIDED "AS IS" AND ANY EXPRESS OR IMPLIED
# WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES OF
# MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NON-INFRINGEMENT
# ARE DISCLAIMED.  IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS
# BE LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
# CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
# SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR
# BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
# WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE
# OR OTHERWISE) ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN
# IF ADVISED OF THE POSSIBILITY OF SUCH DAMAGE.
#=============================================================================


function configure_zram_parameters() {
    # The defaults of this phone: 4GB of lz4 and a swappiness of 100. KamiOS (Settings > KamiOS Extensions > Memory) changes
    # them at the next boot, by itself, with kami-zram.
    local zRamSizeMB=4096

    echo 100 > /proc/sys/vm/swappiness

    if [ -f /sys/block/zram0/disksize ]; then
        echo "lz4" > /sys/block/zram0/comp_algorithm
        echo "${zRamSizeMB}M" > /sys/block/zram0/disksize
        mkswap /dev/block/zram0
        swapon /dev/block/zram0 -p 32758
    fi
}

function configure_memory_parameters() {
    echo 30 > /proc/sys/vm/watermark_scale_factor

    # Watermark boosting only causes extra reclaim churn on <= 8GB devices.
    MemTotalStr=$(grep MemTotal /proc/meminfo)
    MemTotalKb=${MemTotalStr:16:8}
    MemTotalKb=$((MemTotalKb))
    if [ $MemTotalKb -le 8388608 ]; then
        echo 0 > /proc/sys/vm/watermark_boost_factor
    fi

    configure_zram_parameters

    echo 10 > /proc/sys/vm/dirty_ratio
    echo 5  > /proc/sys/vm/dirty_background_ratio
    echo 100 > /proc/sys/vm/vfs_cache_pressure
}

# schedutil with a faster PELT and 500 us between frequency updates
for p in 0 6; do
    echo "schedutil" > /sys/devices/system/cpu/cpufreq/policy$p/scaling_governor
    echo 500 > /sys/devices/system/cpu/cpufreq/policy$p/schedutil/rate_limit_us
done
echo 4 > /proc/sys/kernel/sched_pelt_multiplier

# Reset the RT boost, which is 1024 (max) by default.
echo 0 > /proc/sys/kernel/sched_util_clamp_min_rt_default

echo 0-3 > /dev/cpuset/background/cpus
echo 0-3 > /dev/cpuset/system-background/cpus

echo s2idle > /sys/power/mem_sleep

configure_memory_parameters

console_config=`getprop persist.vendor.console.silent.config`
if [ "$console_config" = "1" ]; then
    echo 0 > /proc/sys/kernel/printk
fi

setprop vendor.post_boot.parsed 1

echo 0 > /proc/sys/vm/panic_on_oom
