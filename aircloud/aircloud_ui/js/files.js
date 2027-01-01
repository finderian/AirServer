(() => {
    'use strict';
    if (!/\/apps\/files(?:\/|$)/.test(location.pathname)) return;
    const uploadInput = () => document.querySelector('.files-list__header-upload-button input[data-cy-upload-picker-input][type="file"]:not([disabled])');
    function update() {
        const panel = document.querySelector('.app-files .files-list__empty .empty-content');
        if (!panel) return;
        const old = panel.querySelector('.aircloud-upload');
        const root = /\/apps\/files\/files(?:\/[0-9]+)?\/?$/.test(location.pathname)
            && (new URLSearchParams(location.search).get('dir') || '/') === '/';
        const show = root && !!uploadInput() && !panel.querySelector('.upload-picker, .empty-content__action button:not(.aircloud-upload)');
        panel.classList.toggle('aircloud-empty', show);
        if (!show) { if (old) old.remove(); return; }
        if (old) return;
        const action = document.createElement('button');
        action.type = 'button';
        action.className = 'aircloud-upload';
        action.textContent = document.documentElement.lang.startsWith('ru') ? 'Загрузить файлы' : 'Upload files';
        action.addEventListener('click', () => {
            const input = uploadInput();
            if (!input) return;
            input.removeAttribute('webkitdirectory');
            input.removeAttribute('directory');
            input.click();
        });
        panel.append(action);
    }
    function init() {
        let scheduled = false;
        const refresh = () => {
            if (scheduled) return;
            scheduled = true;
            requestAnimationFrame(() => { scheduled = false; update(); });
        };
        new MutationObserver(refresh).observe(document.body,{subtree:true,childList:true});
        window.addEventListener('popstate',refresh);
        refresh();
    }
    if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded',init,{once:true});
    else init();
})();
