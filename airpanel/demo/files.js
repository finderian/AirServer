(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const api = window.air;
  const dialog = $('modal');
  const content = $('content');
  const labels = {dir:'Папка',file:'Файл',link:'Ссылка',other:'Системный объект'};
  const paths = {
    plus:'M5 12h14M12 5v14', close:'M6 6l12 12M6 18 18 6',
    back:'M20 12H4m7-7-7 7 7 7', go:'M4 12h16m-7-7 7 7-7 7',
    up:'M12 20V4m-7 7 7-7 7 7', down:'M12 4v16m-7-7 7 7 7-7',
    folder:'M2 7V5a1 1 0 0 1 1-1h6l3 3h8a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2ZM2 9h20',
    file:'M5 4a2 2 0 0 1 2-2h7l5 5v13a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2ZM14 2v6h5M9 12h6M9 16h4',
    link:'M10 14l4-4M7 11 5 13a4.25 4.25 0 0 0 6 6l3-3M10 8l3-3a4.25 4.25 0 0 1 6 6l-2 2',
    search:'M18 10.5a7.5 7.5 0 1 1-15 0 7.5 7.5 0 0 1 15 0ZM16 16l5 5',
    reload:'M20 10a8 8 0 1 0-1.2 7M20 4v6h-6',
    upload:'M4 15v5h16v-5M12 15V3m-5 5 5-5 5 5',
    download:'M4 16v4h16v-4M12 3v12m-5-5 5 5 5-5',
    shield:'M12 2l8 3v6q0 7-8 11-8-4-8-11V5ZM8.5 11.5l2.5 2.5 4.5-5',
    trash:'M3 6h18M6 6l1 15h10l1-15M9 6V3h6v3m-5 4v7m4-7v7',
    home:'M3 11l9-8 9 8M5 10v11h5v-7h4v7h5V10',
    disk:'M3 13 6 4h12l3 9v7H3ZM3 13h18M7 16.5h.2M11 16.5h.2',
    globe:'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0ZM2 12h20M12 2q-8 10 0 20 8-10 0-20',
    config:'M3 7h3m5 0h10M3 17h10m5 0h3M6 5h5v4H6Zm7 10h5v4h-5Z',
    more:'M5 11a1 1 0 1 0 0 2 1 1 0 1 0 0-2m7 0a1 1 0 1 0 0 2 1 1 0 1 0 0-2m7 0a1 1 0 1 0 0 2 1 1 0 1 0 0-2',
    copy:'M9 9h12v12H9zM5 15H3V3h12v2',
    edit:'M4 16 16 4l4 4L8 20l-5 1ZM13 7l4 4',
    user:'M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21q0-7 8-7t8 7',
    move:'M2 7V4h7l3 3h9v12H2ZM7 13h9m-3-3 3 3-3 3'
  };
  function icon(key) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg','svg');
    svg.setAttribute('viewBox','0 0 24 24');
    svg.setAttribute('aria-hidden','true');
    svg.classList.add(key);
    const path = document.createElementNS(svg.namespaceURI,'path');
    path.setAttribute('d', paths[key]);
    svg.append(path);
    return svg;
  }
  function el(tag, text='', cls='') {
    const node = document.createElement(tag);
    node.textContent = text;
    if (cls) node.className = cls;
    return node;
  }
  function button(text, key, fn, cls='') {
    const b = el('button',text,cls);
    b.type = 'button';
    if (key) b.prepend(icon(key));
    b.onclick = fn;
    return b;
  }
  for (const n of document.querySelectorAll('[data-icon]')) {
    n.prepend(icon(n.dataset.icon));
    if (n.ariaLabel) n.title = n.ariaLabel;
  }
  const shortcuts = [
    ['/', 'Весь сервер','disk'], ['/home/demo','Домашняя','home'],
    ['/var/www','Сайты','globe'], ['/etc','Настройки','config'],
    ['/opt','Программы','folder'], ['/var/log','Журналы','file'],
    ['/mnt/storage','Хранилище','disk'], ['/srv/aircloud/files','AirCloud','folder']
  ];
  for (const [path,name,key] of shortcuts) {
    const b = button(name,key,()=>navigate(path));
    b.title = path;
    $('shortcuts').append(b);
  }
  const join = (dir,name) => (dir==='/'?'':dir)+'/'+name;
  const basename = path => path.split('/').pop();
  const cloud = path => /^\/(?:srv\/aircloud|mnt\/storage)(?:\/|$)/.test(path);
  const cloudWarning = 'Данные Nextcloud меняйте через AirCloud. Прямая правка может нарушить синхронизацию и шифрование.';
  const binPolicy = 'Очистка после 7 дней запускается только в режиме администратора. В /tmp они могут исчезнуть раньше при перезагрузке.';
  const dateFormat = new Intl.DateTimeFormat('ru-RU',{dateStyle:'short',timeStyle:'short'});
  const date = t => t==null ? '—' : dateFormat.format(t*1000);
  const collator = new Intl.Collator('ru',{numeric:true});
  function size(bytes) {
    if (!Number.isFinite(bytes)) return '—';
    const i = Math.max(0,Math.min(4,Math.floor(Math.log(bytes)/Math.log(1024))));
    return (bytes/1024**i).toLocaleString('ru-RU',{maximumFractionDigits:1})+' '+['Б','КиБ','МиБ','ГиБ','ТиБ'][i];
  }
  const pageSize = 100;
  let dir = '/', bin = false, items = [], page = 0, order = 'name', direction = 1;
  let skipped = 0, busy = false, dirty = false, ready = false;
  const historyStack = [];
  function notice(text='', type='', target=dialog.open ? $('feedback') : $('notice')) {
    target.textContent = text;
    target.hidden = !text;
    target.className = type;
  }
  async function run(fn, message='Выполняю…') {
    if (busy) return;
    busy = true;
    document.body.setAttribute('aria-busy','true');
    const pending = setTimeout(()=>notice(message),250);
    const progress = text => {clearTimeout(pending);notice(text)};
    notice();
    try {
      await fn(progress);
    } catch (e) {
      notice(e.message || String(e),'error');
    } finally {
      clearTimeout(pending);
      busy = false;
      document.body.removeAttribute('aria-busy');
    }
  }
  document.addEventListener('click',e=>{
    if (busy && e.target.closest('button')) {e.preventDefault();e.stopPropagation()}
  },true);
  function controls() {
    $('path').value = dir;
    $('address').hidden = $('up').hidden = $('dots').hidden = bin;
    $('binTitle').hidden = !bin;
    $('upload').disabled = $('create').disabled = bin || !ready || !api.admin;
    $('up').disabled = dir==='/';
    $('back').disabled = !historyStack.length;
    $('admin').hidden = $('create').hidden = $('upload').hidden = true;
    $('admin').setAttribute('aria-pressed',String(api.admin));
    $('admin').replaceChildren(icon('shield'),api.admin?'Администратор · выйти':'Права администратора');
    for (const b of $('shortcuts').children) {
      if (!bin && b.title===dir) b.setAttribute('aria-current','location');
      else b.removeAttribute('aria-current');
    }
    if (bin) $('bin').setAttribute('aria-current','location');
    else $('bin').removeAttribute('aria-current');
    $('search').placeholder = bin?'Поиск в корзине':'Поиск в папке';
    const note = (api.admin?'':'Только просмотр. Демонстрационные данные хранятся в браузере. ')+(bin
      ? 'У пользователя и администратора отдельные корзины. '+binPolicy+(skipped?' Осталось неочищенных записей — '+skipped+'. Проверьте права и подключение диска.':'')
      : cloud(dir) ? cloudWarning : '');
    $('note').textContent = note;
    $('note').hidden = !note;
    $('note').classList.toggle('caution',!bin);
  }
  async function load(path, method='push') {
    const asBin = path === null;
    const data = await api.request(asBin ? {op:'bin'} : {op:'list',path});
    const changed = asBin!==bin || (!asBin && dir!==data.path);
    if (method==='pop') historyStack.pop();
    if (changed) {
      if (method==='push' && ready) historyStack.push(bin ? null : dir);
      $('search').value = '';
      page = 0;
      if (asBin!==bin) {order = asBin?'deleted':'name';direction = asBin?-1:1}
    }
    if (!asBin) dir = data.path;
    items = asBin ? data.items.map(x=>({...x,name:basename(x.path)})) : data.items;
    bin = asBin;
    skipped = data.skipped || 0;
    ready = true;
    controls();
    render(changed);
    notice();
  }
  const current = () => bin ? null : dir;
  const navigate = (path,method) => run(async()=>{
    try {await load(path,method)}
    catch(e) {
      controls();
      throw new Error((path===null?'Корзина':path)+' — '+e.message);
    }
  },'Читаю каталог…');
  function render(reset=true) {
    const query = $('search').value.toLowerCase();
    const filtered = items.filter(x =>
      (bin || $('hidden').checked || !x.name.startsWith('.')) &&
      (bin?x.path:x.name).toLowerCase().includes(query)
    );
    filtered.sort((a,b)=>{
      const group = Number(b.type==='dir') - Number(a.type==='dir');
      if (group && !bin) return group;
      const diff = typeof a[order]==='number' ? a[order]-b[order] : collator.compare(a[order],b[order]);
      return direction*(diff || collator.compare(a.name,b.name));
    });
    const pages = Math.ceil(filtered.length/pageSize);
    page = Math.max(0,Math.min(page,pages-1));
    document.querySelector('.pager').hidden = pages<2;
    $('prev').disabled = page===0;
    $('next').disabled = page+1>=pages;
    $('page').textContent = (page+1)+' из '+pages;
    $('count').textContent = 'Показано '+filtered.length+(filtered.length===items.length?'':' из '+items.length);
    $('empty').hidden = !!filtered.length;
    $('empty').textContent = filtered.length ? '' : !ready?'Каталог недоступен':items.length?'Нет совпадений':bin?'Корзина пуста':'В папке пусто';
    const cols = bin ? {name:'Имя',size:'Размер',deleted:'Удалено',expires:'До'} :
      {name:'Имя',size:'Размер',mtime:'Изменено',owner:'Владелец',mode:'Права'};
    $('columns').replaceChildren();
    for (const [key,label] of Object.entries(cols)) {
      const cls = ['mtime','deleted','expires'].includes(key)?'date':key==='name'?'':key;
      const th = el('th','',cls);
      const b = button(label,null,()=>{
        direction = order===key?-direction:1;
        order = key; page = 0;
        render();
        $('columns').querySelector('[aria-sort] button').focus();
      });
      if (key===order) {
        b.append(icon(direction>0?'up':'down'));
        th.setAttribute('aria-sort',direction>0?'ascending':'descending');
      }
      th.append(b);
      $('columns').append(th);
    }
    $('columns').append(el('th'));
    const frag = document.createDocumentFragment();
    for (const x of filtered.slice(page*pageSize,(page+1)*pageSize)) {
      const tr = el('tr');
      const path = bin?x.path:join(dir,x.name);
      const name = button('',x.type==='dir'?'folder':x.type==='link'?'link':'file',()=>{
        if (bin) details(x);
        else if (x.type==='dir'||x.dir) navigate(path);
        else if (x.type==='file') edit(path,x);
        else details(x);
      },'name');
      const title = el('span',x.name);
      if (bin) title.append(el('small',x.path));
      else if (x.type==='link') title.append(el('small','→ '+x.target));
      name.append(title);
      const td = el('td');
      td.append(name);
      tr.append(td,el('td',x.type==='dir'?'—':size(x.size),'size'));
      if (bin) tr.append(el('td',date(x.deleted),'date'),el('td',date(x.expires),'date'));
      else {
        const owner = el('td',x.owner,'owner');
        owner.title = x.owner;
        tr.append(el('td',date(x.mtime),'date'),owner,el('td',x.mode,'mode'));
      }
      const actions = el('td');
      const more = button('','more',()=>details(x),'bare');
      more.title = 'Действия с «'+x.name+'»';
      more.setAttribute('aria-label',more.title);
      actions.append(more);
      tr.append(actions);
      tr.oncontextmenu = e => {e.preventDefault();if (!busy) details(x)};
      frag.append(tr);
    }
    $('rows').replaceChildren(frag);
    if (reset) document.querySelector('.listing').scrollTop = 0;
  }
  function close() {
    dirty = false;
    dialog.close();
    content.replaceChildren();
    dialog.className = '';
    $('heading').textContent = '';
    notice();
  }
  function show(title,path='') {
    if (dialog.open) dialog.close();
    dialog.className = '';
    $('heading').textContent = title;
    content.replaceChildren();
    if (path) content.append(el('code',path));
    if (cloud(path)) content.append(el('p',cloudWarning,'warn'));
    notice('','',$('feedback'));
    dialog.showModal();
  }
  function dismiss() {
    if (busy) return;
    if ($('cancelFolder')) return $('cancelFolder').click();
    if (!dirty) return close();
    if ($('discard')) return $('discard').focus();
    const discard = button('Закрыть без сохранения','close',close,'danger');
    discard.id = 'discard';
    notice('В редакторе остались изменения. ','error');
    $('feedback').append(discard);
    discard.focus();
  }
  $('dismiss').onclick = dismiss;
  dialog.oncancel = e=>{e.preventDefault();dismiss()};
  window.addEventListener('beforeunload',e=>{
    if (dirty) {e.preventDefault();e.returnValue=''}
  });
  function form(fields, label, fn, danger=false) {
    const f = el('form');
    f.autocomplete = 'off';
    for (const [name,text,val=''] of fields) {
      const field = el('label',text);
      const input = el(name==='text'?'textarea':'input');
      input.name = name;
      input.value = val;
      input.spellcheck = false;
      input.autocapitalize = 'off';
      input.required = name!=='text';
      field.append(input);
      f.append(field);
    }
    const actions = el('div','','end');
    const cancel = button('Отмена',null,dismiss);
    const submit = el('button',label,danger?'danger':'primary');
    actions.append(cancel,submit);
    f.append(actions);
    content.append(f);
    f.onsubmit = e=>{
      e.preventDefault();
      if (busy) return;
      const data = Object.fromEntries(new FormData(f));
      const controls = Array.from(f.elements);
      controls.forEach(n=>n.disabled=true);
      run(async progress=>{
        try {await fn(data, progress)}
        finally {controls.forEach(n=>n.disabled=false)}
      });
    };
    (f.querySelector('input,textarea') || cancel).focus();
    f.querySelector('input')?.select();
    return f;
  }
  function nameInDir(name) {
    if (!name || name.includes('/') || ['.','..'].includes(name)) throw new Error('Укажите одно имя без косой черты.');
    return join(dir,name);
  }
  async function done(text,id) {
    close();
    try {await load(current(),'reload')}
    catch(e) {notice(text+' Не удалось обновить список. '+e.message,'error');return}
    notice(text,'success');
    if (id) $('notice').append(button('Вернуть','back',()=>run(()=>mutate({op:'restore',id},'Восстановлено'))));
  }
  async function mutate(q,message) {
    const data = await api.request(q);
    await done(message,q.op==='trash'?data.id:null);
  }
  function newItem(op) {
    if (op==='create') return edit(null);
    const link = op==='link';
    show(link?'Символическая ссылка':'Новая папка',dir);
    const fields = [['name',link?'Имя ссылки':'Имя папки']];
    if (link) fields.push(['target','Путь к цели']);
    form(fields,'Создать',({name,target})=>mutate({op,path:nameInDir(name),target},link?'Ссылка создана':'Папка создана'));
  }
  function edit(path,x) {
    run(async()=>{
      if (path && !dialog.open) details(x);
      const {text,version} = path ? await api.request({op:'read',path,version:x.version}) : {text:''};
      if(!api.admin){
        show('Просмотр файла',path);
        dialog.className='editor';
        const preview=el('textarea');
        preview.readOnly=true;
        preview.spellcheck=false;
        preview.setAttribute('aria-label','Содержимое файла');
        preview.value=text;
        content.append(el('p','Только просмотр · UTF-8'),preview);
        return;
      }
      const breaks = new Set(text.match(/\r\n|\r|\n/g));
      if (breaks.size>1) throw new Error('В файле разные типы переноса строк. Скачайте его, чтобы сохранить исходное форматирование.');
      const eol = breaks.values().next().value || '\n';
      const ending = eol==='\n'?'LF':eol==='\r'?'CR':'CRLF';
      show(path?'Редактирование':'Новый файл',path || dir);
      dialog.className = 'editor';
      const fields = path?[]:[['name','Имя файла']];
      fields.push(['text','Текст · UTF-8 · '+ending+' · до 4 МиБ',text]);
      const f = form(fields,path?'Сохранить':'Создать',data=>mutate({
        op:path?'save':'create',path:path || nameInDir(data.name),text:data.text.replace(/\n/g,eol),version
      },path?'Изменения сохранены':'Файл создан'));
      f.oninput = ()=>{dirty=true;notice()};
      f.onkeydown = e=>{
        if ((e.ctrlKey || e.metaKey) && e.code==='KeyS') {e.preventDefault();f.requestSubmit()}
      };
    },'Открываю файл…');
  }
  function destination(op,label,src,x) {
    show(label,src.path);
    const f = form([['dest','Полный путь с именем',src.path]],label,({dest})=>{
      if (!dest.startsWith('/')) throw new Error('Укажите путь от корня /');
      return mutate({...src,op,dest},op==='copy'?'Скопировано':'Перемещено');
    });
    const input = f.elements.dest;
    const warn = el('p',cloudWarning,'warn');
    input.oninput = ()=>{warn.hidden = cloud(src.path) || !cloud(input.value)};
    input.oninput();
    const choose = button('Выбрать папку','folder',()=>browse(dir));
    f.lastChild.before(choose,warn);
    const panel = el('div','','folderPicker');
    content.append(panel);
    function finish(path) {
      if (path) input.value = join(path,basename(input.value) || x.name);
      panel.replaceChildren();
      $('heading').textContent = label;
      f.hidden = false;
      input.oninput();
      input.focus();
      notice();
    }
    function browse(folder) {
      run(async()=>{
        const {path,items} = await api.request({op:'list',path:folder});
        f.hidden = true;
        $('heading').textContent = 'Выбрать папку';
        const tools = el('div','','tools');
        const up = button('Выше','up',()=>browse(path.slice(0,path.lastIndexOf('/'))||'/'));
        const root = button('Корень /','disk',()=>browse('/'));
        up.disabled = root.disabled = path==='/';
        tools.append(up,root);
        const folders = items.filter(i=>i.type==='dir'||i.dir).sort((a,b)=>collator.compare(a.name,b.name));
        const list = el('div','','folders');
        const search = el('input');
        search.type = 'search';
        search.placeholder = 'Найти папку';
        search.setAttribute('aria-label',search.placeholder);
        const draw = (start=0) => {
          const names = folders.filter(i=>i.name.toLowerCase().includes(search.value.toLowerCase()));
          if (!start) list.replaceChildren();
          for (const i of names.slice(start,start+pageSize)) {
            list.append(button(i.name,i.dir?'link':'folder',()=>browse(join(path,i.name))));
          }
          if (!names.length) list.append(el('p',folders.length?'Нет совпадений':'Вложенных папок нет'));
          if (start+pageSize<names.length) {
            const more = button('Показать ещё',null,()=>{more.remove();draw(start+pageSize)});
            list.append(more);
          }
        };
        search.oninput = ()=>draw();
        draw();
        const end = el('div','','end');
        const cancel = button('Назад','back',()=>finish());
        cancel.id = 'cancelFolder';
        end.append(cancel,button('Выбрать эту папку',null,()=>finish(path),'primary'));
        panel.replaceChildren(tools,el('code',path),search,list,end);
        if (folders.length<=8) search.hidden = true;
        cancel.focus({preventScroll:true});
        notice();
      },'Загружаю папки…');
    }
  }
  function details(x) {
    const path = bin?x.path:join(dir,x.name);
    show(x.name,path);
    const summary = [labels[x.type],x.type==='file'?size(x.size):''];
    if (bin) summary.push('Удалено '+date(x.deleted),'Хранится до '+date(x.expires));
    else summary.push(date(x.mtime),x.owner,x.mode);
    content.append(el('p',summary.filter(Boolean).join(' · ')));
    const actions = el('div','','actions');
    const action = (label,key,fn,cls) => actions.append(button(label,key,fn,cls));
    if (!api.admin) {
      if(!bin && x.type==='file') action('Просмотреть','file',()=>edit(path,x));
      if(!bin && x.type==='dir') action('Открыть','folder',()=>{close();navigate(path)});
      if(!bin && x.type==='link'){
        content.append(el('code','→ '+(x.resolved||x.target)));
        if(x.resolved) action('Открыть цель','link',()=>{
          if(x.dir){close();navigate(x.resolved)}else edit(x.resolved,{});
        });
      }
      content.append(el('p','Только просмотр. Изменения доступны администратору.'),actions);
      return;
    }
    if (bin) {
      action('Восстановить','back',()=>{
        show('Восстановить на прежнее место?',path);
        form([],'Восстановить',()=>mutate({op:'restore',id:x.id},'Восстановлено'));
      });
      action('Удалить навсегда','trash',()=>{
        show('Удалить навсегда?',path);
        content.append(el('p','Восстановить этот объект из корзины больше не получится.'));
        form([],'Удалить навсегда',()=>mutate({op:'purge',id:x.id},'Удалено навсегда'),true);
      },'danger');
    } else {
      const src = {path,version:x.version};
      if (x.type==='file') {
        action('Редактировать','edit',()=>edit(path,x));
        action('Скачать','download',()=>run(async progress=>{
          await api.download(path,n=>progress('Скачивание · '+Math.round(n*100)+' %'));
          close();
          notice('Файл передан браузеру','success');
        }));
      } else if (x.type==='link') {
        content.append(el('code','→ '+(x.resolved||x.target)));
        if (x.resolved) action('Открыть цель','link',()=>{
          if (x.dir) {close();navigate(x.resolved)}
          else edit(x.resolved,{});
        });
      } else if (x.type==='dir') action('Открыть','folder',()=>{close();navigate(path)});
      if (x.type!=='other') {
        action('Переименовать','edit',()=>{
          show('Переименовать',path);
          form([['name','Новое имя',x.name]],'Переименовать',({name})=>mutate({...src,op:'move',dest:nameInDir(name)},'Имя изменено'));
        });
        for (const [op,key,label] of [['copy','copy','Копировать'],['move','move','Переместить']]) {
          action(label,key,()=>destination(op,label,src,x));
        }
        if (x.type!=='link') {
          action('Права','shield',()=>{
            show('Изменить права',path);
            form([['mode','Права в восьмеричной форме',x.mode]],'Применить',({mode})=>mutate({...src,op:'chmod',mode},'Права изменены'));
          });
          action('Владелец','user',()=>{
            show('Изменить владельца',path);
            form([['owner','Пользователь:группа',x.owner]],'Применить',({owner})=>mutate({...src,op:'chown',owner},'Владелец изменён'));
          });
        }
        action('В корзину','trash',()=>{
          show('Переместить в корзину?',path);
          content.append(el('p',(x.type==='dir'?'Вместе со всем содержимым. ':'')+binPolicy));
          form([],'В корзину',()=>mutate({...src,op:'trash'},'Перемещено в корзину'),true);
        },'danger');
      }
    }
    content.append(actions);
  }
  $('create').onclick = ()=>{
    show('Создать',dir);
    const actions = el('div','','actions');
    actions.append(button('Новый файл','file',()=>newItem('create')),button('Новая папка','folder',()=>newItem('mkdir')),button('Ссылка','link',()=>newItem('link')));
    content.append(actions);
  };
  $('upload').onclick = ()=>$('picker').click();
  $('picker').onchange = ()=>{
    const files = Array.from($('picker').files);
    $('picker').value = '';
    if (!files.length) return;
    show('Загрузить на сервер',dir);
    content.append(el('p','До 256 МиБ на файл. Существующие файлы останутся без изменений.'));
    const names = el('code',files.map(f=>f.name+' · '+size(f.size)).join('\n'));
    content.append(names);
    form([],'Загрузить',async(_,progress)=>{
      const failed = [];
      for (const f of files) {
        try {
          await api.upload(nameInDir(f.name),f,n=>progress(f.name+' · '+Math.round(n*100)+' %'));
        } catch(e) {failed.push(f.name+' — '+e.message)}
      }
      const result = 'Загружено '+(files.length-failed.length)+' из '+files.length;
      await done(result);
      if (failed.length) notice([result,...failed].join('\n'),'error');
    });
  };
  async function switchMode(value) {
    await api.setAdmin(value);
    close();
    items = [];
    ready = false;
    historyStack.length = 0;
    controls();
    render();
    try {await load(current(),'reload')}
    catch(e) {
      await load('/','reload');
      notice('Открыт корневой каталог. '+e.message,'error');
    }
  }
  $('admin').onclick = ()=>{
    if (api.admin) return run(()=>switchMode(false));
    show('Включить права администратора?');
    content.append(el('p','Сначала включите административный доступ в Cockpit. Изменения системных файлов могут остановить сервер. Для этого режима действует отдельная корзина.'));
    form([],'Включить',()=>switchMode(true));
  };
  $('bin').onclick = ()=>navigate(null);
  $('address').onsubmit = e=>{
    e.preventDefault();
    const path = $('path').value;
    navigate(path.startsWith('/')?path:join(dir,path));
  };
  $('path').onkeydown = e=>{if(e.key==='Escape') $('path').value=dir};
  $('up').onclick = ()=>navigate(dir.slice(0,dir.lastIndexOf('/'))||'/');
  $('back').onclick = ()=>navigate(historyStack.at(-1),'pop');
  $('reload').onclick = ()=>navigate(current(),'reload');
  $('prev').onclick = ()=>{page--;render()};
  $('next').onclick = ()=>{page++;render()};
  $('search').oninput = $('hidden').onchange = ()=>{page=0;render()};
  window.addEventListener('air-revoked',()=>{
    dirty=false;
    content.replaceChildren();
    $('rows').replaceChildren();
    location.reload();
  });
  controls();
  navigate('/home/demo');
})();
