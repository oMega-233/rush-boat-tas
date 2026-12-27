# Rush Boat · 五分钟出船

《Mindustry》水上飙车大会 TAS。Crest 路线在 **4:59.95** 放出第一艘 Sei，后两艘各间隔 1129 tick。

使用 Mindustry 160.8、Fish 八队练习图西南出生点、3 倍建造、2 倍单位生产。按每秒 60 tick 计时，成绩仅验证了种子 11。

## 复现

Linux 需要 Bash、curl、Python 3.12+、支持 C++17 的 g++ 和 JDK 21。先[准备练习存档](fixtures/README.md)，再从仓库根目录运行以下命令。首次构建会下载并校验官方服务端。

```bash
./setup.sh
cd tools/world-observer/examples/rush-boat/theory
python3 qualify.py routes/crest.txt --seed 11 --limit 17999
```

看到 `Sei=[17997, 19126, 20255]` 和 `PASS` 即复现成功。脚本在无界面模式下回放，不含视频录制工具。

## 路线

前期用密铺机械钻和手搬省下物流成本，提前启动超速。建造 T4 时，三架 Poly 从第一帧起就参与施工。

[建造顺序](tools/world-observer/examples/rush-boat/theory/routes/crest.txt) · [搬运策略](tools/world-observer/examples/rush-boat/theory/routes/crest.haul) · [求解器与实验记录](tools/world-observer/examples/rush-boat/theory/README.md)

本项目原创内容采用 [GPL-3.0-only](LICENSE)。地图、第三方素材和视频不在授权范围内，详见[来源与许可](NOTICE.md)。
