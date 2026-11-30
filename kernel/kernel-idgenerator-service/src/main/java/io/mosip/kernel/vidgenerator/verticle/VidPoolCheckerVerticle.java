package io.mosip.kernel.vidgenerator.verticle;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;

import io.mosip.kernel.idgenerator.verticle.HttpServerVerticle;
import io.mosip.kernel.vidgenerator.constant.EventType;
import io.mosip.kernel.vidgenerator.constant.VidLifecycleStatus;
import io.mosip.kernel.vidgenerator.service.VidService;
import io.vertx.core.AbstractVerticle;
import io.vertx.core.DeploymentOptions;
import io.vertx.core.Future;
import io.vertx.core.Verticle;
import io.vertx.core.eventbus.DeliveryOptions;
import io.vertx.core.eventbus.EventBus;
import io.vertx.core.eventbus.MessageConsumer;
import io.vertx.core.logging.Logger;
import io.vertx.core.logging.LoggerFactory;

/**
 * Worker verticle that refills the VID pool when unused count is below threshold.
 * <p>
 * Consumes {@link EventType#CHECKPOOL} and {@link EventType#INITPOOL}; sends
 * {@link EventType#GENERATEPOOL}. CHECKPOOL is debounced by
 * {@code mosip.kernel.vid.pool-check-cooldown-ms} (default 30s); a suppressed
 * signal schedules one deferred check at the cooldown boundary. Generation in
 * progress skips the count. On successful INITPOOL it deploys
 * {@link HttpServerVerticle}. Threshold is {@code mosip.kernel.vid.min-unused-threshold}.
 * </p>
 */
public class VidPoolCheckerVerticle extends AbstractVerticle {

	private static final Logger LOGGER = LoggerFactory.getLogger(VidPoolCheckerVerticle.class);

	private VidService vidService;

	private Environment environment;

	private long threshold;

	private ApplicationContext context;

	/**
	 * Resolves {@link VidService} and pool threshold from {@code context}.
	 *
	 * @param context Spring context
	 */
	public VidPoolCheckerVerticle(final ApplicationContext context) {
		this.context = context;
		this.vidService = this.context.getBean(VidService.class);
		this.environment = this.context.getBean(Environment.class);
		this.threshold = Objects.requireNonNullElse(environment.getProperty("mosip.kernel.vid.min-unused-threshold", Long.class), 0L);
		this.poolCheckCooldownMs = Objects.requireNonNullElse(
				environment.getProperty("mosip.kernel.vid.pool-check-cooldown-ms", Long.class), 30000L);
	}

	private AtomicBoolean locked = new AtomicBoolean(false);

	private final long poolCheckCooldownMs;

	private volatile long lastPoolCheckMillis;

	/** Vert.x timer id for a deferred CHECKPOOL; {@code -1} when none is pending. */
	private volatile long deferredCheckTimerId = -1;

	/**
	 * Registers CHECKPOOL and INITPOOL event-bus consumers.
	 *
	 * @param startFuture completed after consumers are registered
	 */
	@Override
	public void start(Future<Void> startFuture) {
		EventBus eventBus = vertx.eventBus();
		MessageConsumer<String> checkPoolConsumer = eventBus.consumer(EventType.CHECKPOOL);
		DeliveryOptions deliveryOptions = new DeliveryOptions();
		deliveryOptions.setSendTimeout(environment.getProperty("mosip.kernel.vid.pool-population-timeout", Long.class));
		checkPoolConsumer.handler(handler -> {
			if (locked.get()) {
				LOGGER.info("locked generation");
				return;
			}
			long now = System.currentTimeMillis();
			if (lastPoolCheckMillis > 0 && now - lastPoolCheckMillis < poolCheckCooldownMs) {
				scheduleDeferredCheck(poolCheckCooldownMs - (now - lastPoolCheckMillis));
				return;
			}
			lastPoolCheckMillis = now;
			long noOfFreeVids = vidService.fetchVidCount(VidLifecycleStatus.AVAILABLE);
			LOGGER.info("no of vid free present are {}", noOfFreeVids);
			if (noOfFreeVids < threshold) {
				locked.set(true);
				eventBus.send(EventType.GENERATEPOOL, noOfFreeVids, deliveryOptions, replyHandler -> {
					if (replyHandler.succeeded()) {
						locked.set(false);
						LOGGER.info("population of pool done");
					} else if (replyHandler.failed()) {
						locked.set(false);
						LOGGER.error("population failed with cause ", replyHandler.cause());
					}
				});
			} else {
				LOGGER.info("event type is send {} eventBus{}", handler.isSend(), eventBus);
			}
		});

		MessageConsumer<String> initPoolConsumer = eventBus.consumer(EventType.INITPOOL);
		initPoolConsumer.handler(initPoolHandler -> {
			long start = System.currentTimeMillis();
			long noOfFreeVids = vidService.fetchVidCount(VidLifecycleStatus.AVAILABLE);
			LOGGER.info("no of vid free present are {}", noOfFreeVids);
			LOGGER.info("value of threshold is {} and lock is {}", threshold, locked.get());
			boolean isEligibleForPool = noOfFreeVids < threshold && !locked.get();
			LOGGER.info("is eligible for pool {}", isEligibleForPool);
			if (isEligibleForPool) {
				locked.set(true);
				eventBus.send(EventType.GENERATEPOOL, noOfFreeVids, deliveryOptions, replyHandler -> {
					if (replyHandler.succeeded()) {
						locked.set(false);
						deployHttpVerticle(start);
						LOGGER.info("population of init pool done");
					} else if (replyHandler.failed()) {
						locked.set(false);
						LOGGER.error("population failed with cause ", replyHandler.cause());
						initPoolHandler.fail(100, replyHandler.cause().getMessage());
					}
				});
			} else {
				deployHttpVerticle(start);
			}
		});
	}

	/**
	 * Ensures a suppressed CHECKPOOL still runs a count when the cooldown expires.
	 * Reuses one pending timer so a burst of fetches during the window is one query.
	 *
	 * @param delayMs remaining cooldown in milliseconds
	 */
	private void scheduleDeferredCheck(long delayMs) {
		if (deferredCheckTimerId != -1) {
			return;
		}
		long delay = Math.max(delayMs, 1L);
		deferredCheckTimerId = vertx.setTimer(delay, id -> {
			deferredCheckTimerId = -1;
			if (locked.get()) {
				scheduleDeferredCheck(poolCheckCooldownMs);
				return;
			}
			lastPoolCheckMillis = 0;
			vertx.eventBus().publish(EventType.CHECKPOOL, EventType.CHECKPOOL);
		});
	}

	/**
	 * Cancels a pending deferred CHECKPOOL so it cannot fire after undeploy.
	 */
	@Override
	public void stop() {
		long timerId = deferredCheckTimerId;
		deferredCheckTimerId = -1;
		if (timerId != -1) {
			vertx.cancelTimer(timerId);
		}
	}

	/**
	 * Deploys {@link HttpServerVerticle} after the VID pool is ready.
	 *
	 * @param start epoch millis when INITPOOL handling started
	 */
	private void deployHttpVerticle(long start) {
		Verticle httpVerticle = new HttpServerVerticle(context);
		DeploymentOptions opts = new DeploymentOptions();
		vertx.deployVerticle(httpVerticle, opts, res -> {
			if (res.failed()) {
				LOGGER.info("Failed to deploy verticle " + httpVerticle.getClass().getSimpleName() + " " + res.cause());
			} else if (res.succeeded()) {
				LOGGER.info("population of pool is done starting fetcher verticle");
				LOGGER.info("Starting vidgenerator service... ");
				LOGGER.info("service took {} ms to pool and start", (System.currentTimeMillis() - start));
				LOGGER.info("Deployed verticle " + httpVerticle.getClass().getSimpleName());
			}
		});

	}
}
