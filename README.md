# Koreplay

基于 [TVBoxOS](https://github.com/q215613905/TVBoxOS)（作者 jun）的二次开发版本，拆分为 TV 端与手机端两个客户端。
上游版权与许可（GPL-3.0，见 `LICENSE`）一并保留。

## 模块

| 模块 | 说明 |
|---|---|
| `core` | 全部与界面无关的逻辑 |
| `app-tv` | TV 端，applicationId `com.koreplay.tv` |
| `app-mobile` | 手机端，applicationId `com.koreplay.mobile` |

模块划分、构建方式、接入点详见 [`docs/项目结构.md`](docs/项目结构.md)。

## 构建

需要 JDK 17。

```bash
./gradlew :app-tv:assembleJavaRelease       # TV 端
./gradlew :app-mobile:assembleJavaRelease   # 手机端
```

release 签名读取项目根目录的 `keystore.properties`（不入库）。该文件缺失时 release 产出未签名包，debug 不受影响。

## 接口配置示例

=== Source Code - Editing the app default settings ===

    //searchable:搜索开关	        0:关闭 1:启用
    //filterable:首页可选	        0:否 1:是
    //playerType:播放器类型	        0:系统 1:IJK 2:EXO
    //采集接口类型		        0:xml 1:json 3:jar 4:remote
    //parses解析类型		0:嗅探,自带播放器 1:解析,返回直链
    //直播参数说明                   ua:用户自定义ua epg:节目网址 logo:台标网址
    
    {
	"spider": "./your.jar",
	"wallpaper": "./api/img",
	"sites": [],
	"parses": [], 
	"hosts": [
		"cache.ott.ystenlive.itv.cmvideo.cn=base-v4-free-mghy.e.cdn.chinamobile.com",
		"cache.ott.bestlive.itv.cmvideo.cn=ip"
	],
	"lives": [],
	"rules": [],
	"doh": [
		{
			"name": "騰訊",
			"url": "https://doh.pub/dns-query"
		},
		{
			"name": "阿里",
			"url": "https://dns.alidns.com/dns-query"
		},
		{
			"name": "360",
			"url": "https://doh.360.cn/dns-query"
		}
	]
    }
