/* Read-only replacement for the Cockpit transport. All paths are virtual. */
(() => {
  const files = new Map([
    ['/home/demo/Проекты/AirServer.md', 'AirServer\n\nПанель читает файлы через Cockpit. В этом примере каталог находится в памяти вкладки.'],
    ['/home/demo/Документы/Проверка сайта.txt', '1. Проверить конфигурацию Nginx.\n2. Перечитать её.\n3. Проверить код ответа и размер страницы.'],
    ['/home/demo/README.md', '# Файлы сервера\n\nВыберите «Сайты» слева, откройте index.html.\nВернитесь назад и включите скрытые файлы, чтобы увидеть .editorconfig.'],
    ['/home/demo/.editorconfig', 'root = true\n[*]\ncharset = utf-8\nend_of_line = lf'],
    ['/home/demo/Сервисы.txt', 'AirCloud · Nextcloud\nAirPanel · Cockpit\nAirRouter · standby'],
    ['/home/demo/Телеметрия.csv', 't,cpu,rx_mbps\n0,15,3.8\n1,19,4.1\n2,17,4.0'],
    ['/home/demo/Расписание.txt', 'Фоновые задания — каждые пять минут.\nКопирование — ежедневно.'],
    ['/var/www/index.html', '<!doctype html>\n<title>AirServer</title>\n<h1>Локальный пример</h1>'],
    ['/etc/aircloud-cron.timer', '[Timer]\nOnCalendar=*:0/5\nPersistent=true'],
    ['/opt/tv/sample.json', '{"router":"standby","series":[[18,41,37.5,2,1]]}'],
    ['/var/log/demo.log', '10:00:00  cloud job finished\n10:05:00  cloud job finished'],
    ['/mnt/storage/Архив/Описание.txt', 'В демонстрации нет резервных копий.'],
    ['/srv/aircloud/files/Облако.txt', 'С файлами облака работают через Nextcloud.']
  ]);
  const dirs = new Set(['/']);
  const parent = p => p.slice(0, p.lastIndexOf('/')) || '/';
  for (const path of files.keys()) {
    for (let p = parent(path); p !== '/'; p = parent(p)) dirs.add(p);
  }
  window.air = Object.freeze({
    admin: false,
    async request({op, path}) {
      if (op === 'bin') return {items: []};
      if (op === 'read' && files.has(path)) return {text: files.get(path), version: 'demo'};
      if (op !== 'list' || !dirs.has(path)) throw Error('Такого пути нет в демо.');
      const items = [];
      for (const p of [...dirs, ...files.keys()]) {
        if (p === '/' || parent(p) !== path) continue;
        const dir = dirs.has(p);
        items.push({
          name: p.split('/').pop(), type: dir ? 'dir' : 'file', version: 'demo',
          owner: 'demo', mode: dir ? '0755' : '0644', mtime: 1798804800 - items.length * 960,
          size: dir ? 0 : new TextEncoder().encode(files.get(p)).length
        });
      }
      return {path, items};
    }
  });
})();
