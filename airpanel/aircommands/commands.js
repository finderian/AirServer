"use strict";
(() => {
  const $ = id => document.getElementById(id);
  const admin = cockpit.permission({admin:true});
  const modal = $("ask");
  const controls = [$("site"), $("reboot"), $("poweroff")];
  const siteTool = "/usr/local/sbin/airserver-site";
  let state = null, version = 0;
  const wait = ms => new Promise(resolve => setTimeout(resolve,ms));
  let busy = false;
  let pending = null;
  const power = {
    siteOff: {
      question:"Выключить сайт site.example.org?",
      description:"Посетители увидят сообщение о временной недоступности. Сайт останется закрытым до нажатия «Включить сайт», даже после перезагрузки Ubuntu. Файлы останутся на месте.",
      label:"Выключить сайт"
    },
    reboot: {
      question:"Перезагрузить сервер AirServer?",
      description:"Сайт и консоль временно отключатся. Сохрани открытые файлы. После загрузки Ubuntu снова открой панель.",
      label:"Перезагрузить",
      command:["/usr/bin/systemctl","--no-block","reboot"],
      submitted:"Команда перезагрузки принята. Дождись запуска сервера и обнови страницу."
    },
    poweroff: {
      question:"Выключить сервер AirServer?",
      description:"Сайт и консоль отключатся. Убедись, что у тебя есть доступ к кнопке питания или к другому устройству с настроенным Wake-on-LAN.",
      label:"Выключить",
      command:["/usr/bin/systemctl","--no-block","poweroff"],
      submitted:"Команда выключения принята. Соединение с панелью скоро закроется."
    }
  };
  function updateAccess(){
    $("access").hidden = admin.allowed !== false;
    for(const button of controls) button.disabled = busy || admin.allowed !== true;
    $("site-on").disabled = busy || admin.allowed !== true || state!=="off";
    $("site-off").disabled = busy || admin.allowed !== true || state!=="on";
    if(admin.allowed !== true && modal.open) cancel();
  }
  function show(kind,text){
    const box=$("result");
    box.className=kind;
    box.textContent=text;
    box.hidden=false;
  }
  function message(err){
    if(err?.problem==="access-denied") return "Включи административный доступ в верхней панели Cockpit.";
    return String(err?.message || err || "Нет ответа от сервера.").slice(0,1000);
  }
  const privileged = argv => cockpit.spawn(argv,{superuser:"require",err:"message"});
  function displayState(value){
    state=value==="on"||value==="off"?value:null;
    const label=$("site-state");
    label.textContent=state==="on"?"Включён":state==="off"?"Выключен":"Нет данных";
    label.dataset.state=state||"unknown";
    updateAccess();
  }
  async function refresh(){
    if(busy || document.hidden || cockpit.hidden)return;
    const id=++version;
    try {
      const current=(await cockpit.spawn([siteTool,"status"],{err:"message"})).trim();
      if(id===version && !busy)displayState(current);
    }catch(e){if(id===version && !busy)displayState(null);}
    try{
      const wol=(await cockpit.spawn(["/usr/bin/cat","/sys/class/net/eth0/device/power/wakeup"],{err:"message"})).trim();
      if($("wol-state") && id===version){
        $("wol-state").textContent=wol==="enabled"?"Wake-on-LAN включён":"Wake-on-LAN отключён";
        $("wol-state").dataset.state=wol;
      }
    }catch(e){if($("wol-state"))$("wol-state").textContent="Нет данных";}
  }
  async function toggleSite(next){
    if(busy || modal.open || admin.allowed !== true || state!==(next==="off"?"on":"off")) return;
    busy=true; version++; updateAccess();
    show("progress",next==="off"?"Закрываю сайт для посетителей…":"Открываю сайт…");
    try {
      const actual=(await privileged([siteTool,next])).trim();
      if(actual!==next)throw new Error("Состояние сайта не подтверждено.");
      displayState(actual);
      show("success",next==="off"?"Сайт выключен. Проверка HTTPS вернула 503. Консоль доступна.":"Сайт включён. Главная страница ответила по HTTPS · 200 OK.");
    }catch(e){show("error","Не удалось переключить сайт. "+message(e));}
    finally{busy=false;updateAccess();refresh();}
  }
  const checkSite = () => cockpit.spawn([
    "/usr/bin/curl","-q","--noproxy","*","-fsS","--max-time","5",
    "--resolve","site.example.org:443:127.0.0.1","--output","/dev/null",
    "--write-out","%{response_code} %{size_download}","https://site.example.org/"
  ],{err:"message"});
  async function reloadSite(){
    if(busy || modal.open || admin.allowed !== true) return;
    busy=true; updateAccess();
    let failure="Проверка конфигурации не пройдена. Nginx не перезагружался.";
    try {
      show("progress","Проверяю конфигурацию Nginx…");
      await privileged(["/usr/sbin/nginx","-t","-q"]);
      show("progress","Перезагружаю Nginx без остановки сервера…");
      failure="Не удалось перезагрузить Nginx.";
      await privileged(["/usr/bin/systemctl","reload","nginx.service"]);
      if((await cockpit.spawn([siteTool,"status"],{err:"message"})).trim()==="off"){
        displayState("off");
        show("success","Настройки Nginx перечитаны. Сайт остаётся выключенным.");
        return;
      }
      show("progress","Проверяю главную страницу site.example.org…");
      failure="Команда перезагрузки отправлена, но проверка сайта не прошла.";
      for(const delay of [400,1000,1800]){
        await wait(delay);
        try {
          const [code,size]=(await checkSite()).trim().split(/\s+/);
          if(code!=="200" || !(Number(size)>0)) throw new Error("Сайт вернул HTTP "+code+" или пустую страницу.");
          show("success","Nginx перечитал настройки. Главная страница site.example.org отвечает по HTTPS · 200 OK.");
          return;
        } catch(e) {if(delay===1800) throw e;}
      }
    } catch(e) { show("error",failure+"\n"+message(e)); }
    finally {busy=false; updateAccess();}
  }
  function confirmPower(key){
    if(busy || modal.open || admin.allowed !== true) return;
    pending=power[key];
    $("question").textContent=pending.question;
    $("description").textContent=pending.description;
    $("approve").textContent=pending.label;
    $("approve").className=key==="reboot" ? "primary" : "stop";
    modal.showModal();
    $("cancel").focus();
  }
  function cancel(){
    pending=null;
    if(modal.open) modal.close();
  }
  async function applyPower(){
    if(!modal.open || !pending || busy || admin.allowed !== true) return;
    const job=pending;
    if(job===power.siteOff){cancel();return toggleSite("off");}
    busy=true;
    cancel(); updateAccess();
    show("progress","Отправляю команду серверу…");
    try {
      await privileged(job.command);
      show("success",job.submitted);
    } catch(e) {
      if(["disconnected","terminated","no-host"].includes(e?.problem)){
        show("progress","Связь с сервером прервалась. Проверь его состояние, прежде чем повторять команду.");
        return;
      }
      show("error","Сервер не подтвердил выполнение команды.\n"+message(e));
      busy=false; updateAccess();
    }
  }
  $("site").onclick=reloadSite;
  $("phone").onclick=()=>{
    const expanded=$("profile").hidden;
    $("profile").hidden=!expanded;
    $("phone").setAttribute("aria-expanded",String(expanded));
    $("phone").textContent=expanded?"Скрыть настройки":"Показать настройки";
  };
  $("site-on").onclick=()=>toggleSite("on");
  $("site-off").onclick=()=>{if(state==="on")confirmPower("siteOff");};
  $("reboot").onclick=()=>confirmPower("reboot");
  $("poweroff").onclick=()=>confirmPower("poweroff");
  $("approve").onclick=applyPower;
  $("cancel").onclick=cancel;
  modal.addEventListener("cancel",cancel);
  const hidePrompt=()=>{if(cockpit.hidden || document.hidden)cancel();};
  cockpit.addEventListener("visibilitychange",hidePrompt);
  document.addEventListener("visibilitychange",hidePrompt);
  admin.addEventListener("changed",updateAccess);
  updateAccess();
  cockpit.addEventListener("visibilitychange",refresh);
  document.addEventListener("visibilitychange",refresh);
  refresh();setInterval(refresh,20000);
})();
