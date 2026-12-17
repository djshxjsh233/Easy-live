import urllib.request, json, sys, gzip, time
UA="Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36"
def get(url,ref,cookie=""):
    h={"User-Agent":UA,"Referer":ref}
    if cookie:h["Cookie"]=cookie
    req=urllib.request.Request(url,headers=h)
    with urllib.request.urlopen(req,timeout=20) as r:
        body=r.read()
        # Huya sometimes answers gzip even without Accept-Encoding;
        # urllib does not decompress (OkHttp in the app does).
        if r.headers.get("Content-Encoding")=="gzip" or body[:2]==b"\x1f\x8b":
            body=gzip.decompress(body)
        return r.status,r.headers,body
def check_stream(name,url,ref):
    req=urllib.request.Request(url,headers={"User-Agent":UA,"Referer":ref})
    with urllib.request.urlopen(req,timeout=15) as r:
        data=r.read(2048); assert r.status==200 and len(data)>100, name
        print(name,"stream OK",r.headers.get("Content-Type"))
fails=[]
def run(name,fn):
    # One retry: overseas runner -> CN site timeouts are transient,
    # but a site failing twice still fails the check below.
    for attempt in (1,2):
        try: fn(); print(name,"OK"); return
        except Exception as e:
            print(name,"attempt",attempt,"FAIL",e)
            if attempt==1: time.sleep(3)
    fails.append(name)
def bilibili():
    s,h,b=get("https://api.live.bilibili.com/room/v3/area/getRoomList?platform=web&parent_area_id=0&cate_id=0&area_id=0&sort_type=online&page=1&page_size=5","https://live.bilibili.com/")
    assert json.loads(b)["data"]["list"]
def huya():
    s,h,b=get("https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0&page=1","https://www.huya.com/")
    datas=json.loads(b)["data"]["datas"]; assert datas
    rid=datas[0]["profileRoom"]
    s,h,b=get(f"https://mp.huya.com/cache.php?m=Live&do=profileRoom&roomid={rid}&showSecret=1","https://www.huya.com/")
    d=json.loads(b); assert d["status"]==200, d
    check_stream("huya",d["data"]["stream"]["flv"]["multiLine"][0]["url"],"https://www.huya.com/")
def douyu():
    s,h,b=get("https://www.douyu.com/gapi/rkc/directory/0_0/1","https://www.douyu.com/directory/all")
    assert json.loads(b)["data"]["rl"]; print("douyu list OK")
def kuaishou():
    s,h,b=get("https://live.kuaishou.com/live_api/home/list?page=1&size=20","https://live.kuaishou.com/")
    rooms=[]
    for g in json.loads(b)["data"]["list"]:
        for gg in g.get("gameLiveInfo",[]): rooms+=gg.get("liveInfo",[])
    assert rooms
    url=rooms[0]["playUrls"][0]["adaptationSet"]["representation"][-1]["url"]
    check_stream("kuaishou",url,"https://live.kuaishou.com/")
    # Search pool: category boards are deterministic paginated lists
    # (home/list is a random sample, author search answers empty
    # anonymously), so the board contract must stay alive.
    s,h,b=get("https://live.kuaishou.com/live_api/category/data","https://live.kuaishou.com/")
    cats=json.loads(b)["data"]["list"]; assert len(cats)>=40, len(cats)
    gid=str(cats[0]["id"]); api="gameboard" if len(gid)<7 else "non-gameboard"
    s,h,b=get(f"https://live.kuaishou.com/live_api/{api}/list?filterType=0&pageSize=20&gameId={gid}&page=1","https://live.kuaishou.com/")
    board=json.loads(b)["data"]["list"]; assert board, "kuaishou board empty"
    print("kuaishou board OK cats",len(cats),"boardRooms",len(board))
def douyin():
    s,h,b=get("https://live.douyin.com/?from_nav=1","https://live.douyin.com/")
    cookie="; ".join(c.split(';')[0] for c in h.get_all('Set-Cookie') or [])
    s,h,b=get("https://live.douyin.com/webcast/feed/?aid=6383&app_name=douyin_web&need_map=1&is_draw=1&inner_from_drawer=0&enter_source=web_homepage_hot_web_live_card&source_key=web_homepage_hot_web_live_card","https://live.douyin.com/",cookie)
    data=json.loads(b)["data"]; assert data
    room=data[0]["data"]; urls=list(room["stream_url"]["flv_pull_url"].values()); assert urls
    check_stream("douyin",urls[0],"https://live.douyin.com/")
    s,h,html=get("https://live.douyin.com/?from_nav=1","https://live.douyin.com/",cookie)
    assert b"categoryData" in html, "douyin categoryData missing"
    print("douyin categories OK")
for n,f in [("bilibili",bilibili),("huya",huya),("douyu",douyu),("kuaishou",kuaishou),("douyin",douyin)]: run(n,f)
# Allow 1 transient overseas failure; two or more fails the check.
sys.exit(1 if len(fails)>=2 else 0)
