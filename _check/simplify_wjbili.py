# -*- coding: utf-8 -*-
"""wjbili 第三轮：删冗余功能 + 统一手机端 API 通道。每步打印命中数便于核对。"""
import os
import re
import shutil

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
MAIN = os.path.join(ROOT, "app", "src", "main")
JAVA = os.path.join(MAIN, "java", "com", "RobinNotBad", "BiliClient")
RES = os.path.join(MAIN, "res")

DELETE_FILES = [
    # 公告 / 服务器弹窗 / 首次引导
    "java/com/RobinNotBad/BiliClient/activity/settings/AnnouncementsActivity.java",
    "java/com/RobinNotBad/BiliClient/adapter/AnnouncementAdapter.java",
    "java/com/RobinNotBad/BiliClient/model/Announcement.java",
    "java/com/RobinNotBad/BiliClient/activity/settings/setup/SetupUIActivity.java",
    "java/com/RobinNotBad/BiliClient/activity/settings/setup/IntroductionActivity.java",
    # 追番
    "java/com/RobinNotBad/BiliClient/activity/user/FollowingBangumisActivity.java",
    # 创作中心
    "java/com/RobinNotBad/BiliClient/activity/user/CreativeCenterActivity.java",
    "java/com/RobinNotBad/BiliClient/api/CreativeCenterApi.java",
    # 大会员
    "java/com/RobinNotBad/BiliClient/activity/user/VipActivity.java",
    "java/com/RobinNotBad/BiliClient/api/VipApi.java",
    "java/com/RobinNotBad/BiliClient/model/VipInfo.java",
    # 动态
    "java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicActivity.java",
    "java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoActivity.java",
    "java/com/RobinNotBad/BiliClient/activity/dynamic/DynamicInfoFragment.java",
    "java/com/RobinNotBad/BiliClient/activity/dynamic/send/SendDynamicActivity.java",
    "java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicAdapter.java",
    "java/com/RobinNotBad/BiliClient/adapter/dynamic/DynamicHolder.java",
    "java/com/RobinNotBad/BiliClient/adapter/dynamic/UserDynamicAdapter.java",
    "java/com/RobinNotBad/BiliClient/activity/user/info/UserDynamicFragment.java",
    "java/com/RobinNotBad/BiliClient/api/DynamicApi.java",
    "java/com/RobinNotBad/BiliClient/model/Dynamic.java",
    # 教程
    "java/com/RobinNotBad/BiliClient/activity/TutorialActivity.java",
    "java/com/RobinNotBad/BiliClient/helper/TutorialHelper.java",
    "java/com/RobinNotBad/BiliClient/model/Tutorial.java",
    "java/com/RobinNotBad/BiliClient/model/CustomText.java",
    # 布局
    "res/layout/cell_announcement_list.xml",
    "res/layout/activity_setup_ui.xml",
    "res/layout/activity_setup_introduction.xml",
    "res/layout/activity_creative_center.xml",
    "res/layout/activity_vip.xml",
    "res/layout/cell_dynamic.xml",
    "res/layout/cell_dynamic_action.xml",
    "res/layout/cell_dynamic_child.xml",
    "res/layout/cell_dynamic_article.xml",
    "res/layout/cell_dynamic_image.xml",
    "res/layout/cell_dynamic_video.xml",
    "res/layout/activity_send_dynamic.xml",
    "res/layout/activity_tutorial.xml",
    # 教程 XML 配置
    "res/xml/tutorial_article.xml",
    "res/xml/tutorial_dynamic.xml",
    "res/xml/tutorial_dynamic_info.xml",
    "res/xml/tutorial_message.xml",
    "res/xml/tutorial_recommend.xml",
    "res/xml/tutorial_search.xml",
    "res/xml/tutorial_space.xml",
    "res/xml/tutorial_space_2.xml",
    "res/xml/tutorial_update_install.xml",
    "res/xml/tutorial_video.xml",
    "res/xml/tutorial_video_2.xml",
]

# 教程配图（按前缀匹配）
TUTORIAL_IMG_PREFIX = "tutorial_"

# Manifest 中要移除的 activity
REMOVE_ACTIVITIES = {
    ".activity.user.FollowingBangumisActivity",
    ".activity.user.CreativeCenterActivity",
    ".activity.user.VipActivity",
    ".activity.dynamic.DynamicInfoActivity",
    ".activity.dynamic.DynamicActivity",
    ".activity.dynamic.send.SendDynamicActivity",
    ".activity.TutorialActivity",
    ".activity.settings.AnnouncementsActivity",
    ".activity.settings.setup.SetupUIActivity",
    ".activity.settings.setup.IntroductionActivity",
}

# 这些 api 文件保留原样（自身通道 / 自有服务器 / WBI 密钥链 / 已删功能）
API_SKIP = {
    "BiliAppFallback.java", "BiliAppApi.java", "BiliAppSign.java",
    "ConfInfoApi.java", "CookiesApi.java", "CookieRefreshApi.java",
    "AppInfoApi.java", "DynamicApi.java", "CreativeCenterApi.java", "VipApi.java",
}


def read(p):
    with open(p, "r", encoding="utf-8") as f:
        return f.read()


def write(p, s):
    with open(p, "w", encoding="utf-8", newline="") as f:
        f.write(s)


# 1. 物理删除
deleted, missing = 0, []
for rel in DELETE_FILES:
    p = os.path.join(MAIN, rel)
    if os.path.isfile(p):
        os.remove(p)
        deleted += 1
    else:
        missing.append(rel)
for name in os.listdir(os.path.join(RES, "mipmap-nodpi")):
    if name.startswith(TUTORIAL_IMG_PREFIX):
        os.remove(os.path.join(RES, "mipmap-nodpi", name))
        deleted += 1
# 删空目录
for d in ["activity/dynamic/send", "activity/dynamic", "adapter/dynamic", "activity/settings/setup"]:
    p = os.path.join(JAVA, d)
    if os.path.isdir(p) and not os.listdir(p):
        os.rmdir(p)
print("[1] deleted files:", deleted)
if missing:
    print("    NOT FOUND (check!):", missing)

# 2. Manifest 移除 activity 声明块
mpath = os.path.join(MAIN, "AndroidManifest.xml")
mtext = read(mpath)
blocks = list(re.finditer(r"[ \t]*<activity\b[\s\S]*?(?:/>|</activity>)[ \t]*\n?", mtext))
removed_names = []
out, last = [], 0
for m in blocks:
    block = m.group(0)
    nm = re.search(r'android:name="([^"]+)"', block)
    if nm and nm.group(1) in REMOVE_ACTIVITIES:
        removed_names.append(nm.group(1))
        out.append(mtext[last:m.start()])
        last = m.end()
out.append(mtext[last:])
write(mpath, "".join(out))
print("[2] manifest activities removed:", len(removed_names))
print("    ", sorted(removed_names))
print("    still present:", sorted(set(REMOVE_ACTIVITIES) - set(removed_names)))

# 3. 清除所有 TutorialHelper 调用行与 import
tut_lines = 0
for base, _, files in os.walk(JAVA):
    for fn in files:
        if not fn.endswith(".java"):
            continue
        p = os.path.join(base, fn)
        s = read(p)
        lines = s.splitlines(keepends=True)
        kept = [l for l in lines if "TutorialHelper" not in l]
        n = len(lines) - len(kept)
        if n:
            write(p, "".join(kept))
            tut_lines += n
print("[3] TutorialHelper lines removed:", tut_lines)

# 4. api 包内 GET 请求统一走手机端通道
api_dir = os.path.join(JAVA, "api")
replaced = 0
for fn in sorted(os.listdir(api_dir)):
    if not fn.endswith(".java") or fn in API_SKIP:
        continue
    p = os.path.join(api_dir, fn)
    s = read(p)
    n = s.count("NetWorkUtil.getJson(")
    if n:
        write(p, s.replace("NetWorkUtil.getJson(", "BiliAppFallback.get("))
        replaced += n
        print("    %-28s %d" % (fn, n))
print("[4] NetWorkUtil.getJson -> BiliAppFallback.get:", replaced)
print("DONE")
