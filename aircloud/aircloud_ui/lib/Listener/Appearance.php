<?php
declare(strict_types=1);
namespace OCA\AirCloudUI\Listener;

use OCP\AppFramework\Http\Events\BeforeTemplateRenderedEvent;
use OCP\EventDispatcher\Event;
use OCP\EventDispatcher\IEventListener;
use OCP\Util;

class Appearance implements IEventListener {
    public function handle(Event $event): void {
        if (!$event instanceof BeforeTemplateRenderedEvent) return;
        Util::addStyle('aircloud_ui', 'cloud');
        if ($event->isLoggedIn()) Util::addScript('aircloud_ui', 'files');
    }
}
