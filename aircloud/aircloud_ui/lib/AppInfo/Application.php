<?php
declare(strict_types=1);
namespace OCA\AirCloudUI\AppInfo;

use OCA\AirCloudUI\Listener\Appearance;
use OCP\AppFramework\App;
use OCP\AppFramework\Bootstrap\IBootContext;
use OCP\AppFramework\Bootstrap\IBootstrap;
use OCP\AppFramework\Bootstrap\IRegistrationContext;
use OCP\AppFramework\Http\Events\BeforeTemplateRenderedEvent;

class Application extends App implements IBootstrap {
    public function __construct() { parent::__construct('aircloud_ui'); }
    public function register(IRegistrationContext $context): void {
        $context->registerEventListener(BeforeTemplateRenderedEvent::class, Appearance::class);
    }
    public function boot(IBootContext $context): void {}
}
